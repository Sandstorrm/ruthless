// Removing a device whose tablet is docked (spec: Docking > Removal while docked). The Guard gives up Device Owner when it
// hears the removal; the Dock then uninstalls it over ADB, so nobody has to confirm Android's uninstall prompt.
import { eq } from "drizzle-orm";
import type { Db } from "@/db";
import { devices } from "@/db/schema";
import type { Command } from "./commands";
import { dockedTablets } from "./panel";

/** The first Dock version that knows `uninstall_guard`. An older Dock would reject it, so its tablets are not counted. */
export const UNINSTALL_MIN_DOCK_VERSION = 31;

/** The uninstall is not worth running after this long: the tablet may be gone from the dock. */
const UNINSTALL_EXPIRY_MS = 10 * 60 * 1000;

type Dispatch = (dockId: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }) => Command | null;

/**
 * Queues `uninstall_guard` for the Dock that sees this device's tablet docked. Returns the command, or null when the
 * device is not docked (its Guard then asks for the uninstall itself, as it always did).
 */
export function startUninstall(db: Db, deviceId: string, dispatch: Dispatch, now = Date.now()): Command | null {
  const serial = db.select({ serial: devices.serial }).from(devices).where(eq(devices.id, deviceId)).get()?.serial;
  if (!serial) return null;
  const dockId = dockedTablets(db, now, UNINSTALL_MIN_DOCK_VERSION).get(serial);
  if (!dockId) return null;
  return dispatch(dockId, { type: "uninstall_guard", params: { serial }, expiresAt: now + UNINSTALL_EXPIRY_MS });
}

/** Whether a device that was asked to remove itself is docked, which tells its Guard to leave the uninstall to the Dock. */
export function dockUninstalls(db: Db, deviceId: string, now = Date.now()): boolean {
  const serial = db.select({ serial: devices.serial }).from(devices).where(eq(devices.id, deviceId)).get()?.serial;
  return !!serial && dockedTablets(db, now, UNINSTALL_MIN_DOCK_VERSION).has(serial);
}
