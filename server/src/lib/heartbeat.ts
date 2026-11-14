// Heartbeats (spec: Components > Guard). A heartbeat is a request, not a log entry: the server keeps the latest battery
// reading on the device row and the time it was seen, and the interval is a setting the Guards receive in their policy bundle.
import { eq } from "drizzle-orm";
import type { Db } from "@/db";
import { devices } from "@/db/schema";
import type { components } from "@/generated/schema";
import { HEARTBEAT_DEFAULT_MS, HEARTBEAT_MAX_MS, HEARTBEAT_MIN_MS } from "./heartbeat-limits";
import { getSetting, setSetting } from "./settings";

export type Heartbeat = components["schemas"]["Heartbeat"];

export const HEARTBEAT_KEY = "heartbeat_interval_ms";
export { HEARTBEAT_DEFAULT_MS, HEARTBEAT_MAX_MS, HEARTBEAT_MIN_MS } from "./heartbeat-limits";

/** The interval Guards send heartbeats at. */
export function getHeartbeatMs(db: Db): number {
  const n = Number(getSetting(db, HEARTBEAT_KEY));
  return Number.isInteger(n) && n >= HEARTBEAT_MIN_MS && n <= HEARTBEAT_MAX_MS ? n : HEARTBEAT_DEFAULT_MS;
}

export function setHeartbeatMs(db: Db, ms: number): void {
  setSetting(db, HEARTBEAT_KEY, String(ms));
}

/**
 * How long a Dock can stay quiet and still count as online: two and a half heartbeats, and never less than the Guard's
 * 5 minute sync (a Dock follows the same timer). A device no longer uses this: it is online while its live connection is open.
 */
export function onlineWithinMs(intervalMs: number): number {
  return Math.max(11 * 60 * 1000, Math.round(intervalMs * 2.5));
}

/**
 * Keeps the latest reading and the time. (Authenticating the request already records that the device was seen.) Says
 * whether the battery level or the charging state differs from what was kept, and whether it was the charging state.
 */
export function recordHeartbeat(db: Db, deviceId: string, hb: Heartbeat): { changed: boolean; chargingChanged: boolean } {
  const before = db.select({ batteryPercent: devices.batteryPercent, charging: devices.charging }).from(devices).where(eq(devices.id, deviceId)).get();
  const batteryPercent = hb.batteryPercent >= 0 ? hb.batteryPercent : null;
  db.update(devices).set({ batteryPercent, charging: hb.charging }).where(eq(devices.id, deviceId)).run();
  const chargingChanged = !before || before.charging !== hb.charging;
  return { changed: chargingChanged || before?.batteryPercent !== batteryPercent, chargingChanged };
}
