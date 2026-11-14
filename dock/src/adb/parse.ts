// Reads what adb and `dumpsys` print. Kept apart from the process handling so it can be tested on saved output.
import type { AdbDevice, AdbState } from "./types";

/** `adb devices -l`. */
export function parseDevices(text: string): AdbDevice[] {
  const out: AdbDevice[] = [];
  for (const line of text.split(/\r?\n/)) {
    if (!line.trim() || line.startsWith("*") || line.startsWith("List of devices")) continue;
    const [serial, state] = line.trim().split(/\s+/);
    if (!serial || !state) continue;
    // `recovery`, `sideload`, `no permissions` and so on are not tablets we can work with.
    const known: AdbState | null = state === "device" || state === "unauthorized" || state === "offline" ? state : null;
    if (known) out.push({ serial, state: known });
  }
  return out;
}

export interface TabletFacts {
  serial?: string;
  /** The name the tablet gives itself (Device name in Settings). */
  name?: string;
  model?: string;
  androidVersion?: string;
  batteryPercent?: number;
  charging?: boolean;
  accounts?: number;
  /** The type of each account signed in (`com.google`), never its name. */
  accountTypes?: string[];
  deviceOwner?: string;
  guardVersion?: number;
}

/** The one shell script that gathers everything about a tablet, so a scan costs a single round trip per tablet. */
export const FACTS_SCRIPT = [
  "echo '##serial'; getprop ro.serialno",
  "echo '##name'; settings get global device_name",
  "echo '##model'; getprop ro.product.model",
  "echo '##release'; getprop ro.build.version.release",
  "echo '##battery'; dumpsys battery",
  "echo '##accounts'; dumpsys account",
  "echo '##owner'; dumpsys device_policy",
  "echo '##guard'; dumpsys package me.sandstorm.ruthless.guard | grep versionCode",
  // The last command (grep) fails on a tablet with no Guard, and that must not read as the whole script failing.
  "exit 0",
].join("; ");

function sections(text: string): Record<string, string> {
  const out: Record<string, string> = {};
  let name = "";
  for (const line of text.split(/\r?\n/)) {
    const m = /^##(\w+)$/.exec(line);
    if (m) {
      name = m[1];
      out[name] = "";
    } else if (name) out[name] += `${line}\n`;
  }
  return out;
}

/** `dumpsys battery`. */
export function parseBattery(text: string): { batteryPercent?: number; charging?: boolean } {
  const level = /^\s*level:\s*(\d+)/m.exec(text);
  const powered = [...text.matchAll(/^\s*(AC|USB|Wireless|Dock) powered:\s*(true|false)/gm)];
  return {
    ...(level && { batteryPercent: Number(level[1]) }),
    ...(powered.length > 0 && { charging: powered.some((m) => m[2] === "true") }),
  };
}

/** `dumpsys account`: the accounts signed in, summed over every user on the tablet. Undefined when the output is not recognised. */
export function parseAccounts(text: string): number | undefined {
  const counts = [...text.matchAll(/^\s*Accounts:\s*(\d+)/gm)].map((m) => Number(m[1]));
  return counts.length > 0 ? counts.reduce((a, b) => a + b, 0) : undefined;
}

/** `dumpsys account`: the type of each account (`type=com.google`), over every user. Names are left out on purpose. */
export function parseAccountTypes(text: string): string[] {
  return [...text.matchAll(/^\s*Account \{name=.*?, type=([^}\s]+)\}\s*$/gm)].map((m) => m[1]);
}

/**
 * `dumpsys device_policy`: the Device Owner's component as `package/class`, or undefined when there is none.
 * The block reads `Device Owner:` followed by an indented `admin=ComponentInfo{package/class}` (the wording around it varies by Android version).
 */
export function parseDeviceOwner(text: string): string | undefined {
  const lines = text.split(/\r?\n/);
  const at = lines.findIndex((l) => /^\s*Device Owner\b.*:\s*$/.test(l));
  if (at < 0) return undefined;
  for (const line of lines.slice(at + 1, at + 10)) {
    if (/^\s*$/.test(line) || (/^\S/.test(line) && !/^\s/.test(line))) break;
    const admin = /admin=ComponentInfo\{([^}\s]+)\}/.exec(line);
    if (admin) return admin[1];
    const pkg = /^\s*package=(\S+)/.exec(line);
    if (pkg) return pkg[1];
  }
  return undefined;
}

export function parseFacts(text: string): TabletFacts {
  const s = sections(text);
  const serial = s.serial?.trim();
  const version = /versionCode=(\d+)/.exec(s.guard ?? "");
  return {
    ...(serial && { serial }),
    ...(s.name?.trim() && s.name.trim() !== "null" && { name: s.name.trim() }),
    ...(s.model?.trim() && { model: s.model.trim() }),
    ...(s.release?.trim() && { androidVersion: s.release.trim() }),
    ...parseBattery(s.battery ?? ""),
    ...(parseAccounts(s.accounts ?? "") !== undefined && { accounts: parseAccounts(s.accounts ?? "") }),
    ...(parseAccounts(s.accounts ?? "") ? { accountTypes: parseAccountTypes(s.accounts ?? "") } : {}),
    ...(parseDeviceOwner(s.owner ?? "") && { deviceOwner: parseDeviceOwner(s.owner ?? "") }),
    ...(version && { guardVersion: Number(version[1]) }),
  };
}
