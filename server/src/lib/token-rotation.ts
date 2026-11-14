// The nightly token rotation (spec: Auth, Dock authentication). Once a night, for each tablet an online Dock sees docked, the
// Server makes a new device token and has the Dock hand it to the Guard over ADB, together with the Server's current address.
// The old token stays valid until the new one is first used, so a failed hand-over locks nobody out.
import { and, eq, isNull, lt } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, tokens } from "@/db/schema";
import type { Command } from "./commands";
import { dockedTablets } from "./panel";
import { SERVER_URL_KEY, isLoopback } from "./server-url";
import { getSetting } from "./settings";
import { hashToken, newToken } from "./tokens";
import { getTimeZone, latestAt } from "./zone-time";

/** The first Dock version that knows `rotate_token`. */
export const ROTATE_MIN_DOCK_VERSION = 33;
/** The time of night the rotation becomes due, in the Server's time zone. A device that is not docked then rotates when it next is. */
export const ROTATE_AT = "03:00";
const ROTATE_EXPIRY_MS = 10 * 60 * 1000;
/** A rotation token that was never used is dropped after this long. */
const STALE_MS = 24 * 60 * 60 * 1000;

export const ROTATION_LABEL = "rotation";

type Dispatch = (dockId: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }) => Command | null;

/** Makes a spare device token for [deviceId]. The plain token is returned once. */
export function issueRotationToken(db: Db, deviceId: string, now = Date.now()): string | null {
  const d = db.select({ userId: devices.userId }).from(devices).where(eq(devices.id, deviceId)).get();
  if (!d) return null;
  const token = newToken();
  db.insert(tokens).values({ kind: "device", hash: hashToken(token), userId: d.userId, deviceId, label: ROTATION_LABEL, createdAt: now }).run();
  return token;
}

/**
 * Called when a rotation token authenticates for the first time: it becomes the device's token, and every other token of
 * the device is revoked. A no-op for any other token.
 */
export function completeRotation(db: Db, token: { id: number; label: string | null; usedAt: number | null; deviceId: string | null }, now = Date.now()): void {
  if (token.label !== ROTATION_LABEL || token.usedAt !== null || !token.deviceId) return;
  db.transaction((tx) => {
    tx.update(tokens).set({ usedAt: now }).where(eq(tokens.id, token.id)).run();
    for (const other of tx.select().from(tokens).where(and(eq(tokens.deviceId, token.deviceId!), eq(tokens.kind, "device"), isNull(tokens.revokedAt))).all()) {
      if (other.id !== token.id) tx.update(tokens).set({ revokedAt: now }).where(eq(tokens.id, other.id)).run();
    }
  });
}

/** Queues `rotate_token` for each docked device that is due. Returns how many. Nothing happens until the Server URL is set (the tablets need an address to be given). */
export function rotateTokensDue(db: Db, dispatch: Dispatch, now = Date.now()): number {
  const serverUrl = getSetting(db, SERVER_URL_KEY);
  if (!serverUrl || isLoopback(serverUrl)) return 0;
  const due = latestAt(now, getTimeZone(db), ROTATE_AT);
  const docked = dockedTablets(db, now, ROTATE_MIN_DOCK_VERSION);
  let queued = 0;
  for (const d of db.select().from(devices).where(isNull(devices.removedAt)).all()) {
    const dockId = d.serial ? docked.get(d.serial) : undefined;
    if (!d.serial || !dockId || d.removalRequestedAt !== null || (d.tokenRotatedAt ?? d.pairedAt) >= due) continue;
    const deviceToken = issueRotationToken(db, d.id, now);
    if (!deviceToken) continue;
    db.update(devices).set({ tokenRotatedAt: now }).where(eq(devices.id, d.id)).run();
    if (dispatch(dockId, { type: "rotate_token", params: { serial: d.serial, serverUrl, deviceToken }, expiresAt: now + ROTATE_EXPIRY_MS })) queued++;
  }
  return queued;
}

/** A docked tablet has to have been out of touch this long before the Server takes it back, so a Guard that is only reconnecting is left alone. */
export const CLAIM_AFTER_MS = 2 * 60 * 1000;
/** The Server tries a given tablet this seldom. A hand-over that failed is tried again after this. */
export const CLAIM_EVERY_MS = 10 * 60 * 1000;
const lastClaimed = new Map<string, number>();

/**
 * A tablet goes with the Dock it is plugged into (spec: Docking > Which Server a docked tablet talks to). For each device
 * this Server knows that an online Dock sees docked, whose Guard is not connected here, the Server has the Dock hand the
 * Guard this Server's address and a new token (`rotate_token`, the same hand-over as the nightly rotation). The Guard keeps
 * them only if this Server accepts them. So a tablet that was on the dev Server and is put on the real Dock comes back to
 * the real Server, and the other way round. Returns how many hand-overs were queued.
 */
export function claimDockedDevices(db: Db, dispatch: Dispatch, isLive: (deviceId: string) => boolean, now = Date.now()): number {
  const serverUrl = getSetting(db, SERVER_URL_KEY);
  if (!serverUrl || isLoopback(serverUrl)) return 0;
  const docked = dockedTablets(db, now, ROTATE_MIN_DOCK_VERSION);
  if (docked.size === 0) return 0;
  let queued = 0;
  for (const d of db.select().from(devices).where(isNull(devices.removedAt)).all()) {
    const dockId = d.serial ? docked.get(d.serial) : undefined;
    if (!d.serial || !dockId || d.removalRequestedAt !== null || isLive(d.id)) continue;
    if (d.lastSeenAt !== null && now - d.lastSeenAt < CLAIM_AFTER_MS) continue;
    if (now - (lastClaimed.get(d.id) ?? 0) < CLAIM_EVERY_MS) continue;
    const deviceToken = issueRotationToken(db, d.id, now);
    if (!deviceToken) continue;
    lastClaimed.set(d.id, now);
    db.update(devices).set({ tokenRotatedAt: now }).where(eq(devices.id, d.id)).run();
    if (dispatch(dockId, { type: "rotate_token", params: { serial: d.serial, serverUrl, deviceToken }, expiresAt: now + ROTATE_EXPIRY_MS })) queued++;
  }
  return queued;
}

/** Forgets the claim backoff (tests). */
export const resetClaims = () => lastClaimed.clear();

/** Revokes rotation tokens nobody ever used (the hand-over failed). Returns how many. */
export function revokeStaleRotations(db: Db, now = Date.now()): number {
  return db.update(tokens).set({ revokedAt: now })
    .where(and(eq(tokens.kind, "device"), eq(tokens.label, ROTATION_LABEL), isNull(tokens.usedAt), isNull(tokens.revokedAt), lt(tokens.createdAt, now - STALE_MS))).run().changes;
}
