import { and, eq, isNull } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, users } from "@/db/schema";
import { listFlagGroups, type FlagGroup } from "./logs";

export interface LogFilters {
  users: { id: string; name: string }[];
  /** The devices the Device filter offers: the User's (or everyone's) that are not removed. */
  devices: { id: string; userId: string; name: string }[];
  /** The device the filter ends up on: the requested one, unless it belongs to another User than `userId` (the panel drops it then). */
  deviceId?: string;
  /** The open log chain problems of the scope, one row per device and kind. */
  flagGroups: FlagGroup[];
}

/**
 * What the Logs page builds its filter menus and the log chain alert from, for the Admin app (`GET /api/admin/logs/filters`).
 * Mirrors `server/src/app/(panel)/logs/page.tsx`.
 */
export function logFilters(db: Db, q: { userId?: string; deviceId?: string }): LogFilters {
  const owner = q.deviceId ? db.select({ userId: devices.userId }).from(devices).where(eq(devices.id, q.deviceId)).get()?.userId : undefined;
  const deviceId = q.deviceId && q.userId && owner !== q.userId ? undefined : q.deviceId;
  return {
    users: db.select({ id: users.id, name: users.name }).from(users).orderBy(users.name).all(),
    devices: db.select({ id: devices.id, userId: devices.userId, name: devices.name }).from(devices)
      .where(and(isNull(devices.removedAt), q.userId ? eq(devices.userId, q.userId) : undefined)).all(),
    ...(deviceId && { deviceId }),
    flagGroups: listFlagGroups(db, { userId: q.userId, deviceId }),
  };
}
