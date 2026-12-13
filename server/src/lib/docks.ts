// Docks (spec: Components > Dock, Dock authentication). A Dock is paired with a one-time code from the Admin panel
// and then holds its own revocable token, which only works on `/v1/dock/*`. Its tokens live in `tokens` beside the devices'.
import { and, eq, isNull } from "drizzle-orm";
import { randomBytes, randomUUID } from "node:crypto";
import type { Db } from "@/db";
import type { Command } from "./commands";
import { dockTablets, docks, tokens } from "@/db/schema";
import type { components } from "@/generated/schema";
import { alertsForDockTablets } from "./alerts";
import { tabletCards } from "./dock-tablets";
import { bearer, hashToken, newToken } from "./tokens";

export type DockStatus = components["schemas"]["DockStatus"];
export type DockTablet = components["schemas"]["DockTablet"];

/** How the Server hands a command to a Dock (queued, and sent at once when it is online). */
export type DockDispatch = (dockId: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }) => Command | null;

/** The code ends up in shell history, so it stays valid for a short time and works once. */
export const DOCK_CODE_TTL_MS = 10 * 60 * 1000;

/** No 0, O, 1, I or L, so a code read off a screen is hard to mistype. 31 symbols, 12 of them: about 59 bits. */
const CODE_ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ";

/** Upper case, no spaces or dashes. */
export const normalizeDockCode = (code: string) => code.toUpperCase().replace(/[^A-Z0-9]/g, "");

/** Issues a one-time pairing code for a Dock, shown as `XXXX-XXXX-XXXX`. The plain code is returned once and never stored. */
export function createDockCode(db: Db, now = Date.now()) {
  const bytes = randomBytes(12);
  const plain = Array.from(bytes, (b) => CODE_ALPHABET[b % CODE_ALPHABET.length]).join("");
  const expiresAt = now + DOCK_CODE_TTL_MS;
  db.insert(tokens).values({ kind: "dock_pairing", hash: hashToken(plain), createdAt: now, expiresAt }).run();
  return { code: `${plain.slice(0, 4)}-${plain.slice(4, 8)}-${plain.slice(8)}`, expiresAt };
}

/** Wrong codes are counted so a guesser is slowed down: 10 misses in 10 minutes and pairing says wait, for everyone. */
const MISS_LIMIT = 10;
const MISS_WINDOW_MS = 10 * 60 * 1000;
const g = globalThis as unknown as { __ruthlessDockMisses?: number[] };

export function pairingLocked(now = Date.now()): boolean {
  g.__ruthlessDockMisses = (g.__ruthlessDockMisses ?? []).filter((t) => now - t < MISS_WINDOW_MS);
  return g.__ruthlessDockMisses.length >= MISS_LIMIT;
}

/** Forgets the misses. For tests. */
export function resetPairingMisses(): void {
  g.__ruthlessDockMisses = [];
}

/** A code as it is shown, `XXXX-XXXX-XXXX`, from however it was typed. Null when it cannot be one. */
export function formatDockCode(code: string): string | null {
  const plain = normalizeDockCode(code);
  return plain.length === 12 ? `${plain.slice(0, 4)}-${plain.slice(4, 8)}-${plain.slice(8)}` : null;
}

/**
 * Looks a code up without using it, for the setup link. A code that was never issued counts as a wrong guess, like one
 * sent to pairing; a used or expired one does not.
 */
export function lookUpDockCode(db: Db, code: string, now = Date.now()): { state: "ok"; code: string; expiresAt: number } | { state: "dead" } | { state: "locked" } {
  if (pairingLocked(now)) return { state: "locked" };
  const formatted = formatDockCode(code);
  const row = formatted
    ? db.select().from(tokens).where(and(eq(tokens.hash, hashToken(normalizeDockCode(code))), eq(tokens.kind, "dock_pairing"))).get()
    : undefined;
  if (!formatted || !row) {
    (g.__ruthlessDockMisses ??= []).push(now);
    return { state: "dead" };
  }
  const expiresAt = row.expiresAt ?? 0;
  if (row.usedAt !== null || row.revokedAt !== null || expiresAt <= now) return { state: "dead" };
  return { state: "ok", code: formatted, expiresAt };
}

export interface DockPairInfo {
  name?: string;
  version: number;
  platform: string;
}

/** Trades a valid pairing code for a new Dock and its long-lived token. Returns null for an unknown, used or expired code. */
export function pairDock(db: Db, code: string, info: DockPairInfo, now = Date.now()) {
  const paired = db.transaction((tx) => {
    const row = tx.select().from(tokens)
      .where(and(eq(tokens.hash, hashToken(normalizeDockCode(code))), eq(tokens.kind, "dock_pairing"), isNull(tokens.usedAt), isNull(tokens.revokedAt)))
      .get();
    if (!row || (row.expiresAt ?? Infinity) <= now) return null;
    const dockId = randomUUID();
    const dockToken = newToken();
    tx.insert(docks).values({ id: dockId, name: info.name?.trim() || "Dock", platform: info.platform, version: info.version, pairedAt: now, lastSeenAt: now }).run();
    tx.update(tokens).set({ usedAt: now, dockId }).where(eq(tokens.id, row.id)).run();
    tx.insert(tokens).values({ kind: "dock", hash: hashToken(dockToken), dockId, createdAt: now }).run();
    return { dockId, dockToken };
  });
  if (!paired) (g.__ruthlessDockMisses ??= []).push(now);
  return paired;
}

export interface DockIdentity {
  dockId: string;
}

/** Resolves the Dock bearer token and records that the Dock was seen. */
export function authenticateDock(db: Db, req: Request, now = Date.now()): DockIdentity | null {
  const token = bearer(req);
  if (!token) return null;
  const row = db
    .select({ dockId: docks.id })
    .from(tokens)
    .innerJoin(docks, eq(docks.id, tokens.dockId))
    .where(and(eq(tokens.hash, hashToken(token)), eq(tokens.kind, "dock"), isNull(tokens.revokedAt), isNull(docks.revokedAt)))
    .get();
  if (!row) return null;
  db.update(docks).set({ lastSeenAt: now }).where(eq(docks.id, row.dockId)).run();
  return row;
}

/** Stores a Dock's report: its own facts, and the tablets it sees now in place of the ones it reported before. */
export function reportDockStatus(db: Db, dockId: string, status: DockStatus, now = Date.now()): void {
  storeDockStatus(db, dockId, status, now);
  // A tablet that needs "Set up tablet" or its accounts cleared is an alert (raised once; see alerts.ts).
  const dock = db.select({ id: docks.id, name: docks.name }).from(docks).where(eq(docks.id, dockId)).get();
  if (dock) alertsForDockTablets(db, dock, tabletCards(db, dockId), now);
}

function storeDockStatus(db: Db, dockId: string, status: DockStatus, now: number): void {
  db.transaction((tx) => {
    tx.update(docks).set({
      version: status.version, platform: status.platform, hostname: status.hostname ?? null,
      adbVersion: status.adb?.version ?? null, adbSource: status.adb?.source ?? null, lastSeenAt: now,
    }).where(eq(docks.id, dockId)).run();
    const first = new Map(tx.select({ serial: dockTablets.serial, at: dockTablets.firstSeenAt }).from(dockTablets).where(eq(dockTablets.dockId, dockId)).all().map((r) => [r.serial, r.at]));
    tx.delete(dockTablets).where(eq(dockTablets.dockId, dockId)).run();
    const seen = new Set<string>();
    for (const t of status.tablets) {
      if (seen.has(t.serial)) continue; // The same tablet over USB and wireless debugging: keep the first.
      seen.add(t.serial);
      tx.insert(dockTablets).values({
        dockId, serial: t.serial, adbSerial: t.adbSerial, state: t.state, name: t.name ?? null, model: t.model ?? null, androidVersion: t.androidVersion ?? null,
        batteryPercent: t.batteryPercent ?? null, charging: t.charging ?? null, accounts: t.accounts ?? null, accountTypes: t.accountTypes ? JSON.stringify(t.accountTypes) : null, deviceOwner: t.deviceOwner ?? null,
        guardInstalled: t.guardInstalled ?? null, guardVersion: t.guardVersion ?? null, busy: t.busy ?? null, notice: t.notice?.message ?? null, noticeDriver: t.notice?.driver ?? null,
        firstSeenAt: first.get(t.serial) ?? now, lastSeenAt: now,
      }).run();
    }
  });
}

/** Revokes a Dock: its token stops working at once and it no longer shows. Returns false when it is unknown or already revoked. */
export function revokeDock(db: Db, dockId: string, now = Date.now()): boolean {
  return db.transaction((tx) => {
    const d = tx.select().from(docks).where(eq(docks.id, dockId)).get();
    if (!d || d.revokedAt !== null) return false;
    tx.update(docks).set({ revokedAt: now }).where(eq(docks.id, dockId)).run();
    tx.update(tokens).set({ revokedAt: now }).where(and(eq(tokens.dockId, dockId), isNull(tokens.revokedAt))).run();
    tx.delete(dockTablets).where(eq(dockTablets.dockId, dockId)).run();
    return true;
  });
}
