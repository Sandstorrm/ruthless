// Usage and timed grants as the devices report them (spec: Features > Timers, Multiple devices per User).
// The server never decides anything here: the Guard enforces. It keeps the numbers so devices can share
// daily limits and the panel can show what is running.
import { and, eq, isNull, ne } from "drizzle-orm";
import type { Db } from "@/db";
import { deviceTimers, devices } from "@/db/schema";
import type { components } from "@/generated/schema";

export type TimersReport = components["schemas"]["TimersReport"];
export type TimersReply = components["schemas"]["TimersReply"];
export type GrantState = components["schemas"]["GrantState"];

/** Replaces what a device reported. */
export function storeTimers(db: Db, deviceId: string, report: TimersReport, now = Date.now()): void {
  const row = { day: report.day, usage: JSON.stringify(report.usageMs), granted: JSON.stringify(report.grantedMs ?? {}), grants: JSON.stringify(report.grants), updatedAt: now };
  db.insert(deviceTimers).values({ deviceId, ...row }).onConflictDoUpdate({ target: deviceTimers.deviceId, set: row }).run();
}

/** Adds up per-app time, skipping zeroes. */
function sum(parts: Record<string, number>[]): Record<string, number> {
  const total: Record<string, number> = {};
  for (const p of parts) for (const [app, ms] of Object.entries(p)) if (ms > 0) total[app] = (total[app] ?? 0) + ms;
  return total;
}

/** What the User's other devices last reported for [day]: the part of a shared daily limit that this device cannot see. */
export function othersUsage(db: Db, deviceId: string, userId: string, day: string): TimersReply {
  const rows = db.select({ day: deviceTimers.day, usage: deviceTimers.usage }).from(deviceTimers)
    .innerJoin(devices, eq(devices.id, deviceTimers.deviceId))
    .where(and(eq(devices.userId, userId), isNull(devices.removedAt), ne(deviceTimers.deviceId, deviceId))).all();
  return { day, othersMs: sum(rows.filter((r) => r.day === day).map((r) => JSON.parse(r.usage) as Record<string, number>)) };
}

export interface DeviceTimers {
  deviceId: string;
  day: string;
  usageMs: Record<string, number>;
  /** The part of `usageMs` used under a timed grant. */
  grantedMs: Record<string, number>;
  /** Grants still running by the server's clock. */
  grants: GrantState[];
  updatedAt: number;
}

export interface UserTimers {
  /** The newest day any device reported. */
  day: string | null;
  /** Per app, the User's total across the devices that reported that day. */
  usageMs: Record<string, number>;
  /** Per app, the part of `usageMs` that was used under a timed grant. */
  grantedMs: Record<string, number>;
  devices: DeviceTimers[];
}

/** For the panel: each device's report, and the User's total for the current day. */
export function userTimers(db: Db, userId: string, now = Date.now()): UserTimers {
  const rows = db.select().from(deviceTimers).innerJoin(devices, eq(devices.id, deviceTimers.deviceId))
    .where(and(eq(devices.userId, userId), isNull(devices.removedAt))).all();
  const list: DeviceTimers[] = rows.map(({ device_timers: t }) => ({
    deviceId: t.deviceId, day: t.day, usageMs: JSON.parse(t.usage) as Record<string, number>, grantedMs: JSON.parse(t.granted) as Record<string, number>,
    grants: (JSON.parse(t.grants) as GrantState[]).filter((g) => g.endsAt > now), updatedAt: t.updatedAt,
  }));
  const day = list.map((d) => d.day).sort().at(-1) ?? null;
  const current = list.filter((d) => d.day === day);
  return { day, usageMs: sum(current.map((d) => d.usageMs)), grantedMs: sum(current.map((d) => d.grantedMs)), devices: list };
}

/** A grant command that is not delivered within this long is dropped: a grant that starts hours late would be a surprise. */
export const GRANT_COMMAND_TTL_MS = 2 * 60 * 1000;
