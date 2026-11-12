import { and, eq, isNull } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, tokens } from "@/db/schema";

/**
 * The Guard was removed on the tablet and says so. The device stops showing under its User and can no longer
 * authenticate, but its log entries stay so the removal (and everything before it) can still be read.
 */
export function unregisterDevice(db: Db, deviceId: string, now = Date.now()): void {
  db.transaction((tx) => {
    tx.update(devices).set({ removedAt: now }).where(and(eq(devices.id, deviceId), isNull(devices.removedAt))).run();
    tx.update(tokens).set({ revokedAt: now }).where(and(eq(tokens.deviceId, deviceId), isNull(tokens.revokedAt))).run();
  });
}
