// Quick sign in (spec: Provisioning flow, step 6): one account for every tablet, such as a shared family Google account
// for the Play Store. Its email and password are kept so the Dock can type them into a tablet's sign-in fields over ADB,
// which keeps them off the clipboard. Decided with the user (2026-11-12): the password is plain text in SQLite, never
// returned by the API (only whether one is set), and removed from the command once it is finished. The email is not a
// secret, so the panel can show it. (Formerly the "family account password"; its setting key is unchanged so a saved one survives.)
import { eq } from "drizzle-orm";
import type { Db } from "@/db";
import { devices } from "@/db/schema";
import type { Command } from "./commands";
import { dockedTablets } from "./panel";
import { deleteSetting, getSetting, setSetting } from "./settings";

export const PASSWORD_KEY = "family_password";
export const EMAIL_KEY = "quick_sign_in_email";
/** Quick sign in is off until it is switched on (asked for by the user 2026-11-13). Saved credentials are kept while it is off. */
export const ENABLED_KEY = "quick_sign_in_enabled";

/** The first Dock version that knows `type_password`. An older Dock would reject it. */
export const TYPE_PASSWORD_MIN_DOCK_VERSION = 34;
/** The first Dock version that knows `type_email`. */
export const TYPE_EMAIL_MIN_DOCK_VERSION = 38;
/** A typing request that is not picked up by then is dropped: the person is no longer standing at the field. */
const TYPE_EXPIRY_MS = 2 * 60 * 1000;

/** What `adb shell input text` can type: printable ASCII. */
const TYPEABLE = /^[\x20-\x7e]+$/;
export const MAX_PASSWORD_LENGTH = 128;
export const MAX_EMAIL_LENGTH = 254;

export const isTypeablePassword = (s: string) => s.length <= MAX_PASSWORD_LENGTH && TYPEABLE.test(s);
/** An email is printable ASCII with no spaces. It is not checked further: the sign-in screen does that. */
export const isTypeableEmail = (s: string) => s.length <= MAX_EMAIL_LENGTH && /^[\x21-\x7e]+$/.test(s);

export const hasQuickPassword = (db: Db) => getSetting(db, PASSWORD_KEY) !== undefined;
export const setQuickPassword = (db: Db, password: string) => setSetting(db, PASSWORD_KEY, password);
export const getQuickEmail = (db: Db) => getSetting(db, EMAIL_KEY);
export const setQuickEmail = (db: Db, email: string) => setSetting(db, EMAIL_KEY, email);
export const isQuickSignInEnabled = (db: Db) => getSetting(db, ENABLED_KEY) === "1";
export const setQuickSignInEnabled = (db: Db, enabled: boolean) => (enabled ? setSetting(db, ENABLED_KEY, "1") : deleteSetting(db, ENABLED_KEY));
/** Forgets the email and password. Whether it is switched on stays as it was. */
export function clearQuickSignIn(db: Db) {
  deleteSetting(db, PASSWORD_KEY);
  deleteSetting(db, EMAIL_KEY);
}

/** What the panel needs to know: whether it is switched on, whether each is saved, and the email itself. */
export const quickSignInState = (db: Db) => ({ enabled: isQuickSignInEnabled(db), email: getQuickEmail(db) ?? null, passwordSet: hasQuickPassword(db) });

export type TypeError = { error: "disabled" } | { error: "unknown_device" } | { error: "nothing_saved" } | { error: "not_docked" } | { error: "dock_offline" };

type Dispatch = (dockId: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }) => Command | null;

/**
 * Queues a typing command for the Dock that sees this device's tablet docked. The person has tapped into the field on
 * the tablet first; the Dock types into whatever has focus.
 */
function startTyping(db: Db, deviceId: string, kind: "email" | "password", dispatch: Dispatch, now: number): { command: Command; dockId: string } | TypeError {
  if (!isQuickSignInEnabled(db)) return { error: "disabled" };
  const device = db.select({ serial: devices.serial }).from(devices).where(eq(devices.id, deviceId)).get();
  if (!device) return { error: "unknown_device" };
  const value = getSetting(db, kind === "email" ? EMAIL_KEY : PASSWORD_KEY);
  if (value === undefined) return { error: "nothing_saved" };
  const minDock = kind === "email" ? TYPE_EMAIL_MIN_DOCK_VERSION : TYPE_PASSWORD_MIN_DOCK_VERSION;
  const dockId = device.serial ? dockedTablets(db, now, minDock).get(device.serial) : undefined;
  if (!dockId) return { error: "not_docked" };
  const command = dispatch(dockId, { type: kind === "email" ? "type_email" : "type_password", params: { serial: device.serial!, [kind]: value }, expiresAt: now + TYPE_EXPIRY_MS });
  return command ? { command, dockId } : { error: "dock_offline" };
}

export const startTypePassword = (db: Db, deviceId: string, dispatch: Dispatch, now = Date.now()) => startTyping(db, deviceId, "password", dispatch, now);
export const startTypeEmail = (db: Db, deviceId: string, dispatch: Dispatch, now = Date.now()) => startTyping(db, deviceId, "email", dispatch, now);
