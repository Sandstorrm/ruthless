import { eq, inArray } from "drizzle-orm";
import { randomUUID } from "node:crypto";
import type { Db } from "@/db";
import { policies, settings, users } from "@/db/schema";
import type { components } from "@/generated/schema";
import type { SharedPolicy, UserPolicy } from "./merge";
import { getGrantsCount } from "./grant-settings";
import { getPlayStoreWhileDocked } from "./play-store-setting";
import { getHeartbeatMs } from "./heartbeat";
import { notifyPolicyChanged } from "./live";
import { hashPin, newPinSalt, randomPin } from "./pin";
import type { SharedPolicyInput, UserPolicyInput } from "./validate";

export type PolicyBundle = components["schemas"]["PolicyBundle"];

const SHARED = "shared";

/** Next value of the global counter used for bundle versions. Call inside a transaction. */
function nextCounter(db: Db): number {
  const row = db.select().from(settings).where(eq(settings.key, "policy_counter")).get();
  const next = Number(row?.value ?? 0) + 1;
  db.insert(settings).values({ key: "policy_counter", value: String(next) })
    .onConflictDoUpdate({ target: settings.key, set: { value: String(next) } }).run();
  return next;
}

/** Gives every User a new bundle version, so Guards pull again. For settings that every Guard receives, such as the heartbeat interval. */
export function bumpAllBundles(db: Db): void {
  db.transaction((tx) => {
    tx.update(users).set({ bundleVersion: nextCounter(tx) }).run();
  });
}

/** Gives one User a new bundle version, for something only their devices' bundles carry (a penalty, the docked state). */
export function bumpUserBundle(db: Db, userId: string): void {
  db.transaction((tx) => {
    tx.update(users).set({ bundleVersion: nextCounter(tx) }).where(eq(users.id, userId)).run();
  });
}

/**
 * Makes sure the shared policy exists and has an offline PIN: the PIN is not optional, so one is made up (6 random digits)
 * when none is set. Also ends the old per-User "Off", which no longer exists: those Users follow the shared PIN now.
 */
export function ensureSharedPolicy(db: Db): void {
  db.insert(policies).values({ scope: SHARED, doc: JSON.stringify({ pin: randomPin() }), version: 1, pinSalt: newPinSalt() }).onConflictDoNothing().run();
  if (readRow(db, SHARED)!.doc.pin === undefined) setPin(db, SHARED, null);
  for (const u of db.select().from(users).all()) if (readRow(db, u.id)?.doc.pinOff !== undefined) setPin(db, u.id, null);
}

export function createUser(db: Db, name: string): { id: string; name: string } {
  return db.transaction((tx) => {
    const id = randomUUID();
    tx.insert(users).values({ id, name, createdAt: Date.now(), bundleVersion: nextCounter(tx) }).run();
    tx.insert(policies).values({ scope: id, doc: "{}", version: 1 }).run();
    return { id, name };
  });
}

/**
 * Deletes a User with their devices, tokens, logs and policy. Returns false if the User does not exist.
 * A deleted device's token stops working, so its Guard keeps enforcing the last policy it holds.
 */
export function deleteUser(db: Db, id: string): boolean {
  return db.transaction((tx) => {
    if (!tx.select().from(users).where(eq(users.id, id)).get()) return false;
    tx.delete(policies).where(eq(policies.scope, id)).run(); // No foreign key: scope is "shared" or a user id.
    tx.delete(users).where(eq(users.id, id)).run(); // Cascades to devices, tokens, apps and logs.
    return true;
  });
}

function readRow(db: Db, scope: string) {
  const row = db.select().from(policies).where(eq(policies.scope, scope)).get();
  if (!row) return undefined;
  return { doc: JSON.parse(row.doc) as Record<string, unknown> & { pin?: string; pinOff?: boolean }, version: row.version, pinSalt: row.pinSalt };
}

/** Policy documents including the plain PIN. For the admin side only. */
export function getSharedPolicy(db: Db): SharedPolicy {
  const row = readRow(db, SHARED)!;
  return { ...row.doc, version: row.version } as SharedPolicy;
}

export function getUserPolicy(db: Db, userId: string): UserPolicy | undefined {
  const row = readRow(db, userId);
  return row && ({ ...row.doc, version: row.version } as UserPolicy);
}

function write(db: Db, scope: string, input: { pin?: string; pinOff?: boolean }, affected: () => void) {
  const old = readRow(db, scope)!;
  delete input.pinOff; // There is no "no PIN" any more.
  const pinSalt = input.pin === undefined ? null : input.pin === old.doc.pin && old.pinSalt ? old.pinSalt : newPinSalt();
  db.update(policies).set({ doc: JSON.stringify(input), version: old.version + 1, pinSalt }).where(eq(policies.scope, scope)).run();
  affected();
}

/** Replaces the shared policy. Every User's bundle changes. Returns the new document. */
export function setSharedPolicy(db: Db, input: SharedPolicyInput): SharedPolicy {
  db.transaction((tx) => {
    // A page opened before the Server saw a new app still holds the old list: what the Server learned is never forgotten.
    const row = readRow(tx, SHARED);
    // The PIN is not optional: a document that leaves it out keeps the one stored, or gets a new random one.
    if (input.pin === undefined) input = { ...input, pin: row?.doc.pin ?? randomPin() };
    const stored = row?.doc.knownApps;
    if (Array.isArray(stored)) input = { ...input, knownApps: [...new Set([...(input.knownApps ?? []), ...(stored as string[])])].sort() };
    write(tx, SHARED, input, () => {
      const v = nextCounter(tx);
      tx.update(users).set({ bundleVersion: v }).run();
    });
  });
  notifyPolicyChanged(db);
  return getSharedPolicy(db);
}

/** Replaces a User's policy. Returns undefined if the User does not exist. */
export function setUserPolicy(db: Db, userId: string, input: UserPolicyInput): UserPolicy | undefined {
  if (!readRow(db, userId)) return undefined;
  db.transaction((tx) => {
    write(tx, userId, input, () => {
      tx.update(users).set({ bundleVersion: nextCounter(tx) }).where(eq(users.id, userId)).run();
    });
  });
  notifyPolicyChanged(db, userId);
  return getUserPolicy(db, userId);
}

/**
 * Sets or clears the offline PIN and leaves the rest of the policy as it is. [scope] is "shared" or a User id.
 * Clearing a User's PIN makes their devices use the shared one. The shared PIN cannot be cleared: clearing it
 * makes a new random one. Returns false when the User does not exist. Online devices are told to sync.
 */
export function setPin(db: Db, scope: string, pin: string | null): boolean {
  const row = readRow(db, scope);
  if (!row) return false;
  const { pin: _old, pinOff: _off, ...rest } = row.doc;
  void _old;
  void _off;
  const doc = scope === SHARED ? { ...rest, pin: pin ?? randomPin() } : pin === null ? rest : { ...rest, pin };
  if (scope === SHARED) setSharedPolicy(db, doc as SharedPolicyInput);
  else setUserPolicy(db, scope, doc as UserPolicyInput);
  return true;
}

/** What a device receives: both documents unmerged, the PIN replaced by its hash. */
export function buildBundle(db: Db, userId: string): PolicyBundle | undefined {
  const user = db.select().from(users).where(eq(users.id, userId)).get();
  if (!user) return undefined;
  const rows = db.select().from(policies).where(inArray(policies.scope, [SHARED, userId])).all();
  const shared = rows.find((r) => r.scope === SHARED)!;
  const own = rows.find((r) => r.scope === userId)!;
  const parse = (r: typeof shared) => {
    const { pin, pinOff: _off, ...doc } = JSON.parse(r.doc) as Record<string, unknown> & { pin?: string; pinOff?: boolean };
    void _off;
    return { doc: { ...doc, version: r.version }, pin, salt: r.pinSalt };
  };
  const s = parse(shared);
  const u = parse(own);
  const pinSource = u.pin !== undefined ? u : s;
  return {
    bundleVersion: user.bundleVersion,
    userId,
    shared: s.doc as SharedPolicy,
    user: u.doc as UserPolicy,
    heartbeatIntervalMs: getHeartbeatMs(db),
    grantsCountTowardsLimits: getGrantsCount(db),
    playStoreWhileDocked: getPlayStoreWhileDocked(db),
    pinHash: pinSource.pin !== undefined && pinSource.salt ? hashPin(pinSource.pin, pinSource.salt) : null,
  };
}
