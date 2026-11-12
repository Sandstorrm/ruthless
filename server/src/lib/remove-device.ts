import { and, eq, isNotNull, isNull, lte, min, sql } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, logEntries, tokens } from "@/db/schema";

/** How long an offline device is given to reconnect and remove its Guard before the server forgets it. */
export const REMOVAL_GRACE_MS = 24 * 60 * 60 * 1000;

/**
 * Writes an entry the server itself made about a device (the Guard cannot, it is gone or out of reach). These sit in the
 * same table as the Guard's entries but outside its hash chain: they get negative `seq` values, which no chain uses.
 */
export function serverLog(db: Db, deviceId: string, type: string, data: Record<string, unknown>, now = Date.now()): void {
  const lowest = db.select({ n: min(logEntries.seq) }).from(logEntries).where(and(eq(logEntries.deviceId, deviceId), sql`${logEntries.seq} < 0`)).get()?.n ?? 0;
  db.insert(logEntries).values({
    deviceId, seq: lowest - 1, ts: now, bootElapsedMs: null, type, data: JSON.stringify(data), prevHash: "server", hash: "server", receivedAt: now,
  }).run();
}

/**
 * The admin asked for this device to be removed. A device that is online hears at once; one that is offline is given
 * [REMOVAL_GRACE_MS] to reconnect. Returns false when a request is already waiting or the device is gone.
 */
export function requestRemoval(db: Db, deviceId: string, online: boolean, now = Date.now()): boolean {
  return db.transaction((tx) => {
    const d = tx.select().from(devices).where(eq(devices.id, deviceId)).get();
    if (!d || d.removedAt !== null || d.removalRequestedAt !== null) return false;
    tx.update(devices).set({ removalRequestedAt: now }).where(eq(devices.id, deviceId)).run();
    serverLog(tx, deviceId, "removal_requested", { online }, now);
    return true;
  });
}

/** True while the device owes the server a removal. The policy answer tells the Guard. */
export function removalPending(db: Db, deviceId: string): boolean {
  const d = db.select({ at: devices.removalRequestedAt, gone: devices.removedAt }).from(devices).where(eq(devices.id, deviceId)).get();
  return !!d && d.at !== null && d.gone === null;
}

/**
 * Forgets devices that were asked to remove themselves and never reconnected in time. They stop showing and their token
 * dies, but their logs stay. Returns the ids.
 */
export function forgetExpiredRemovals(db: Db, now = Date.now()): string[] {
  return db.transaction((tx) => {
    const due = tx.select({ id: devices.id }).from(devices)
      .where(and(isNull(devices.removedAt), isNotNull(devices.removalRequestedAt), lte(devices.removalRequestedAt, now - REMOVAL_GRACE_MS))).all()
      .map((r) => r.id);
    for (const id of due) {
      tx.update(devices).set({ removedAt: now }).where(eq(devices.id, id)).run();
      tx.update(tokens).set({ revokedAt: now }).where(and(eq(tokens.deviceId, id), isNull(tokens.revokedAt))).run();
      serverLog(tx, id, "device_forgotten", { reason: "no_reconnect" }, now);
    }
    return due;
  });
}

/**
 * The admin gives up waiting for a device that was asked to remove itself: it is forgotten now, as if the 24 hours had
 * passed. Its token dies and its logs stay. Returns false when no removal is pending for it.
 */
export function forgetPendingNow(db: Db, deviceId: string, now = Date.now()): boolean {
  return db.transaction((tx) => {
    const d = tx.select().from(devices).where(eq(devices.id, deviceId)).get();
    if (!d || d.removedAt !== null || d.removalRequestedAt === null) return false;
    tx.update(devices).set({ removedAt: now }).where(eq(devices.id, deviceId)).run();
    tx.update(tokens).set({ revokedAt: now }).where(and(eq(tokens.deviceId, deviceId), isNull(tokens.revokedAt))).run();
    serverLog(tx, deviceId, "device_forgotten", { reason: "admin" }, now);
    return true;
  });
}
