// What the admin can change about a paired device from the panel: its name, its icon and which User it belongs to.
import { and, eq, isNull } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, tokens, users } from "@/db/schema";
import type { DeviceIcon } from "./device-icons";
import { bumpUserBundle } from "./policies";
import { serverLog } from "./remove-device";

export type EditError = "not_found" | "unknown_user";

/**
 * Renames a device, changes its icon, or moves it to another User, in one go. A move is logged (the entry stays with the
 * device, so its logs go with it), and both Users get a new bundle version. Returns `moved` so the caller can make the
 * device reconnect: the live connection still knows the old User. Nothing changes when anything is wrong.
 */
export function editDevice(
  db: Db, deviceId: string, change: { name?: string; icon?: DeviceIcon; userId?: string }, now = Date.now(),
): { ok: true; moved: boolean } | { error: EditError } {
  return db.transaction((tx) => {
    const d = tx.select().from(devices).where(and(eq(devices.id, deviceId), isNull(devices.removedAt))).get();
    if (!d) return { error: "not_found" as const };
    const to = change.userId !== undefined && change.userId !== d.userId ? tx.select().from(users).where(eq(users.id, change.userId)).get() : undefined;
    if (change.userId !== undefined && change.userId !== d.userId && !to) return { error: "unknown_user" as const };
    const set: Partial<typeof devices.$inferInsert> = {};
    if (change.name !== undefined && change.name !== d.name) set.name = change.name;
    if (change.icon !== undefined && change.icon !== d.icon) set.icon = change.icon;
    if (to) set.userId = to.id;
    if (Object.keys(set).length > 0) tx.update(devices).set(set).where(eq(devices.id, deviceId)).run();
    if (set.name !== undefined) serverLog(tx, deviceId, "device_renamed", { from: d.name, to: set.name }, now);
    if (to) {
      const from = tx.select({ name: users.name }).from(users).where(eq(users.id, d.userId)).get();
      tx.update(tokens).set({ userId: to.id }).where(and(eq(tokens.deviceId, deviceId), isNull(tokens.revokedAt))).run();
      serverLog(tx, deviceId, "device_moved", { fromUserId: d.userId, fromUser: from?.name ?? null, toUserId: to.id, toUser: to.name }, now + 1);
      bumpUserBundle(tx, d.userId);
      bumpUserBundle(tx, to.id);
    }
    return { ok: true as const, moved: !!to };
  });
}
