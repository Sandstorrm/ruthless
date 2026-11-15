// The Wi-Fi network the setup wizard QR code joins before it downloads the Guard (spec: Screens > Setup). Decided with
// the user (2026-11-14): the password is kept in plain text in SQLite, as the Quick sign in password is, because the QR
// code has to carry it. It is never returned by the API (only whether one is set); it is read only when a setup code is made.
import type { Db } from "@/db";
import { deleteSetting, getSetting, setSetting } from "./settings";

export const WIFI_SSID_KEY = "setup_wifi_ssid";
export const WIFI_PASSWORD_KEY = "setup_wifi_password";
export const WIFI_SECURITY_KEY = "setup_wifi_security";
export const WIFI_HIDDEN_KEY = "setup_wifi_hidden";

/** The names Android's `PROVISIONING_WIFI_SECURITY_TYPE` takes. `WPA` covers WPA2 and WPA3 personal networks. */
export const WIFI_SECURITIES = ["WPA", "WEP", "NONE"] as const;
export type WifiSecurity = (typeof WIFI_SECURITIES)[number];

export interface WifiSettings {
  ssid: string;
  password: string | null;
  security: WifiSecurity;
  hidden: boolean;
}

/** What the panel may know: no password, only whether one is saved. */
export interface WifiState {
  ssid: string | null;
  security: WifiSecurity;
  hidden: boolean;
  passwordSet: boolean;
}

export type WifiPatch = { ssid?: string; password?: string; security?: WifiSecurity; hidden?: boolean };
export type WifiError = "ssid_too_long" | "password_required" | "password_too_short" | "password_too_long";

const isSecurity = (s: string | undefined): s is WifiSecurity => (WIFI_SECURITIES as readonly string[]).includes(s ?? "");

export function wifiState(db: Db): WifiState {
  const security = getSetting(db, WIFI_SECURITY_KEY);
  return {
    ssid: getSetting(db, WIFI_SSID_KEY) ?? null,
    security: isSecurity(security) ? security : "WPA",
    hidden: getSetting(db, WIFI_HIDDEN_KEY) === "1",
    passwordSet: getSetting(db, WIFI_PASSWORD_KEY) !== undefined,
  };
}

/** The saved network with its password, for making a setup code. Null when no network name is saved. */
export function getWifi(db: Db): WifiSettings | null {
  const state = wifiState(db);
  if (!state.ssid) return null;
  return { ssid: state.ssid, password: state.security === "NONE" ? null : (getSetting(db, WIFI_PASSWORD_KEY) ?? null), security: state.security, hidden: state.hidden };
}

/** Checks a network the way Android would: a name of up to 32 bytes, and a password the security type accepts. */
export function wifiProblem(w: { ssid: string; password: string | null; security: WifiSecurity }): WifiError | null {
  if (Buffer.byteLength(w.ssid) > 32) return "ssid_too_long";
  if (w.security === "NONE") return null;
  if (!w.password) return "password_required";
  if (w.security === "WPA" && w.password.length < 8) return "password_too_short";
  if (w.security === "WPA" && w.password.length > 64) return "password_too_long"; // 63 characters, or 64 hex digits for the raw key.
  if (w.security === "WEP" && w.password.length < 5) return "password_too_short";
  return null;
}

/**
 * Saves what is in [patch]; what is left out stays as it was. The result has to be a network Android would join, so a
 * change that leaves it unusable (a new security type with the old, too short password, say) is refused and nothing is saved.
 */
export function saveWifi(db: Db, patch: WifiPatch): WifiState | { error: WifiError } {
  const current = getWifi(db);
  const savedPassword = getSetting(db, WIFI_PASSWORD_KEY) ?? null;
  const next = {
    ssid: patch.ssid ?? current?.ssid ?? "",
    security: patch.security ?? wifiState(db).security,
    hidden: patch.hidden ?? wifiState(db).hidden,
    password: patch.password ?? savedPassword,
  };
  const problem = wifiProblem(next);
  if (problem) return { error: problem };
  setSetting(db, WIFI_SSID_KEY, next.ssid);
  setSetting(db, WIFI_SECURITY_KEY, next.security);
  if (next.hidden) setSetting(db, WIFI_HIDDEN_KEY, "1");
  else deleteSetting(db, WIFI_HIDDEN_KEY);
  if (next.security === "NONE") deleteSetting(db, WIFI_PASSWORD_KEY);
  else if (next.password) setSetting(db, WIFI_PASSWORD_KEY, next.password);
  return wifiState(db);
}

export function clearWifi(db: Db): void {
  for (const key of [WIFI_SSID_KEY, WIFI_PASSWORD_KEY, WIFI_SECURITY_KEY, WIFI_HIDDEN_KEY]) deleteSetting(db, key);
}
