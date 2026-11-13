// The shared family Google account's password (spec: Provisioning flow, step 6). It is kept so the Dock can type it into
// a tablet's sign-in field over ADB, which keeps it off the clipboard. Decided with the user (2026-11-12): stored as plain
// text in SQLite, never returned by the API (only whether one is set), and removed from the command once it is finished.
import { eq } from "drizzle-orm";
import type { Db } from "@/db";
import { devices } from "@/db/schema";
import type { Command } from "./commands";
import { dockedTablets } from "./panel";
import { deleteSetting, getSetting, setSetting } from "./settings";

export const FAMILY_PASSWORD_KEY = "family_password";

/** The first Dock version that knows `type_password`. An older Dock would reject it. */
export const TYPE_PASSWORD_MIN_DOCK_VERSION = 34;
/** A typing request that is not picked up by then is dropped: the person is no longer standing at the field. */
const TYPE_EXPIRY_MS = 2 * 60 * 1000;

/** What `adb shell input text` can type: printable ASCII. */
const TYPEABLE = /^[\x20-\x7e]+$/;
export const MAX_PASSWORD_LENGTH = 128;

export const isTypeablePassword = (s: string) => s.length <= MAX_PASSWORD_LENGTH && TYPEABLE.test(s);

export const hasFamilyPassword = (db: Db) => getSetting(db, FAMILY_PASSWORD_KEY) !== undefined;
export const setFamilyPassword = (db: Db, password: string) => setSetting(db, FAMILY_PASSWORD_KEY, password);
export const clearFamilyPassword = (db: Db) => deleteSetting(db, FAMILY_PASSWORD_KEY);

export type TypePasswordError = { error: "unknown_device" } | { error: "no_password" } | { error: "not_docked" } | { error: "dock_offline" };

type Dispatch = (dockId: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }) => Command | null;

/**
 * Queues `type_password` for the Dock that sees this device's tablet docked. The person has tapped into the password
 * field on the tablet first; the Dock types into whatever has focus.
 */
export function startTypePassword(db: Db, deviceId: string, dispatch: Dispatch, now = Date.now()): { command: Command; dockId: string } | TypePasswordError {
  const device = db.select({ serial: devices.serial }).from(devices).where(eq(devices.id, deviceId)).get();
  if (!device) return { error: "unknown_device" };
  const password = getSetting(db, FAMILY_PASSWORD_KEY);
  if (password === undefined) return { error: "no_password" };
  const dockId = device.serial ? dockedTablets(db, now, TYPE_PASSWORD_MIN_DOCK_VERSION).get(device.serial) : undefined;
  if (!dockId) return { error: "not_docked" };
  const command = dispatch(dockId, { type: "type_password", params: { serial: device.serial!, password }, expiresAt: now + TYPE_EXPIRY_MS });
  return command ? { command, dockId } : { error: "dock_offline" };
}
