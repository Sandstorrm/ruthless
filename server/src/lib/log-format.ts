// Turns a log entry into words for the Logs page. The event types and their `data` are in schema/LOGS.md.
// A newer Guard may send types this does not know; those fall back to "key: value" pairs.

export type EventTone = "info" | "bad" | "quiet";

export interface Described {
  label: string;
  summary: string;
  tone: EventTone;
}

const LABELS: Record<string, string> = {
  heartbeat: "Heartbeat",
  boot: "Boot",
  policy_applied: "Policy applied",
  app_usage: "App used",
  screen_on: "Screen on",
  screen_off: "Screen off",
  charging_start: "Charging",
  charging_stop: "Unplugged",
  app_installed: "App installed",
  app_removed: "App removed",
  network_changed: "Network",
  app_blocked_attempt: "Blocked app opened",
  pin_attempt: "PIN attempt",
  installs_override: "Installs allowed",
  grant: "Timed grant",
  rule_blocked: "Blocked by a rule",
  volume_clamped: "Volume lowered",
  setup: "Set up",
  removal_started: "Guard removal",
  removal_requested: "Removal requested",
  device_forgotten: "Device forgotten",
  device_renamed: "Renamed",
  device_moved: "Moved to another User",
  live_connected: "Server: connected",
  live_disconnected: "Server: disconnected",
  live_refused: "Live action refused",
  live_opened: "Live channel opened",
  live_closed: "Live channel closed",
  live_failed: "Live channel failed",
  service_started: "Guard service started",
  doze_changed: "Doze",
  power_save_changed: "Power saving",
  guard_update_committed: "Update handed to Android",
  guard_update_status: "Update status",
  guard_update_session: "Update session",
  flags_dismissed: "Flags dismissed",
  docked: "Docked",
  docking_checked: "Docking check",
  dock_problem: "Dock could not set",
  timeout_started: "Timeout started",
  timeout_ended: "Timeout ended",
  penalty_given: "Penalty",
  penalty_cancelled: "Penalty cancelled",
  token_rotated: "Token rotated",
  guard_update: "Guard update",
  guard_updated: "Guard updated",
  guard_update_failed: "Guard update failed",
  command_ack: "Command done",
  tamper: "Tamper",
};

/** Event types in the order the filter lists them. */
export const EVENT_TYPES = Object.keys(LABELS);

export const eventLabel = (type: string) => LABELS[type] ?? type.replace(/_/g, " ").replace(/^./, (c) => c.toUpperCase());

export function duration(ms: number): string {
  const s = Math.round(ms / 1000);
  if (s < 60) return `${s} s`;
  const m = Math.round(s / 60);
  if (m < 60) return `${m} min`;
  const h = Math.floor(m / 60);
  return m % 60 ? `${h} h ${m % 60} min` : `${h} h`;
}

const RULE_REASONS: Record<string, string> = { daily_limit: "its daily limit", schedule: "its schedule", restricted_day: "a restricted day" };

const BLOCKED_WHY: Record<string, string> = { ...RULE_REASONS, policy: "the app lists", play_store: "the Play Store setting", play_store_screen_on: "the Play Store only shows while docked with the screen off" };

const TAMPER: Record<string, (d: Data, app: (pkg: string) => string) => string> = {
  time_changed: (d) => `The clock was moved ${num(d.deltaMs) !== undefined && num(d.deltaMs)! < 0 ? "back" : "forward"} by ${duration(Math.abs(num(d.deltaMs) ?? 0))}.`,
  usb_debugging_changed: (d) => `USB debugging was turned ${d.enabled ? "on" : "off"}.`,
  user_count_changed: (d) => `Android users changed from ${d.previous} to ${d.count}.`,
  boots_without_guard: (d) => `The device restarted ${d.missed} ${d.missed === 1 ? "time" : "times"} without the Guard noticing (safe mode, or the Guard was stopped).`,
  guard_gap: (d) => `The Guard stopped logging for ${duration(num(d.gapMs) ?? 0)}.`,
  blocked_app_foreground: (d, app) => `${app(str(d.package) ?? "An app")} came to the front although ${BLOCKED_WHY[str(d.reason) ?? ""] ?? "a rule"} blocks it.`,
  admin_disabled: () => "The Guard's device admin was turned off.",
};

type Data = Record<string, unknown>;
const num = (v: unknown) => (typeof v === "number" ? v : undefined);
const str = (v: unknown) => (typeof v === "string" ? v : undefined);

/** `app` turns a package name into what to show for it (its name, and the package too when the panel is set to show them). */
export function describeEvent(type: string, data: Data, app: (pkg: string) => string): Described {
  const label = eventLabel(type);
  const pkg = str(data.package);
  const quiet = (summary: string): Described => ({ label, summary, tone: "quiet" });
  const info = (summary: string): Described => ({ label, summary, tone: "info" });
  switch (type) {
    case "heartbeat":
      return quiet([num(data.batteryPercent) !== undefined && `Battery ${data.batteryPercent}%${data.charging ? ", charging" : ""}`, data.online === false && "offline"].filter(Boolean).join(", "));
    case "boot":
      return quiet(num(data.bootCount) !== undefined ? `Boot number ${data.bootCount}` : "");
    case "policy_applied":
      return info(num(data.bundleVersion) !== undefined ? `Policy version ${data.bundleVersion}` : "");
    case "app_usage":
      if (pkg) return info(`${app(pkg)} for ${duration(num(data.durationMs) ?? 0)}`);
      break;
    case "screen_on":
    case "screen_off":
      return info("");
    case "charging_start":
      return info(`Plugged in${str(data.plugged) && data.plugged !== "none" ? ` (${data.plugged})` : ""}${num(data.batteryPercent) !== undefined ? ` at ${data.batteryPercent}%` : ""}`);
    case "charging_stop":
      return info(num(data.batteryPercent) !== undefined ? `At ${data.batteryPercent}%` : "");
    case "app_installed":
      if (pkg) return info(`${app(pkg)} ${data.replaced ? "was updated" : "was installed"}`);
      break;
    case "app_removed":
      if (pkg) return info(`${app(pkg)} was removed`);
      break;
    case "network_changed":
      return info(data.connected === false ? "Disconnected" : `Connected${str(data.transport) && data.transport !== "none" ? ` over ${data.transport === "wifi" ? "Wi-Fi" : data.transport}` : ""}`);
    case "pin_attempt":
      return info(data.success ? "Correct PIN" : `Wrong PIN${num(data.lockedMs) ? `, locked for ${duration(num(data.lockedMs)!)}` : ""}`);
    case "setup":
      return info(
        (num(data.version) !== undefined ? `Guard version ${data.version} set up on this device` : "Guard set up on this device")
        + (data.batteryExempt === true ? ", exempt from battery optimization" : data.batteryExempt === false ? ", not exempt from battery optimization, so Android may stop it to save power" : ""),
      );
    case "removal_started":
      return { label, summary: "The Guard is being removed from this device. It unregistered itself from the User.", tone: "bad" };
    case "removal_requested":
      return { label, summary: data.online ? "Removal requested from the panel. The device was online and is removing its Guard." : "Removal requested from the panel. The device was offline: it has 24 hours to reconnect and remove its Guard.", tone: "bad" };
    case "device_forgotten":
      return { label, summary: str(data.reason) === "admin" ? "The admin stopped waiting for the device to remove itself, so the server forgot it." : "The device did not reconnect within 24 hours of the removal request, so the server forgot it.", tone: "bad" };
    case "device_renamed":
      return info(`Renamed from ${str(data.from) ?? "its old name"} to ${str(data.to) ?? "a new name"}`);
    case "device_moved":
      return info(`Moved from ${str(data.fromUser) ?? "another User"} to ${str(data.toUser) ?? "another User"}`);
    case "docked":
      return info(data.docked === true ? "Counted as docked: installs are allowed and the Play Store shows while the screen is off" : "No longer counted as docked");
    case "docking_checked": {
      const result = str(data.result);
      const stay = num(data.stayMinutes);
      const when = stay ? ` (docked at the deadline and for ${stay} min after it)` : " (docked at the deadline)";
      if (result === "docked") return info(`Docked in time${when}`);
      if (result === "missed") return { label, summary: `Not docked in time${when}`, tone: "bad" };
      return { label, summary: `Docking not checked: ${str(data.reason) ?? "nothing to judge it by"}`, tone: "quiet" };
    }
    case "dock_problem": {
      const problems = Array.isArray(data.problems) ? data.problems.filter((p): p is string => typeof p === "string") : [];
      return { label, summary: problems.join(" ") || "The Dock could not set something on this device.", tone: "bad" };
    }
    case "timeout_started": {
      const minutes = num(data.minutes);
      const warn = num(data.warnMinutes);
      if (data.extended === true) return info(`Made ${minutes ?? "?"} min longer`);
      return info(`${minutes ? `Locked for ${minutes} min` : "Locked until it is ended"}${warn ? `, after a ${warn} min warning` : ""}`);
    }
    case "timeout_ended": {
      const by = str(data.by);
      return info(by === "admin" ? "Ended by an admin" : by === "pin" ? "Ended on the device with the PIN" : by === "time" ? "Its time ran out" : "");
    }
    case "penalty_given":
      return { label, summary: str(data.type) === "restricted_day" ? `Restricted day for ${str(data.day) ?? "the next day"}: only always-on apps work` : `${num(data.minutes) ?? "?"} min taken off every daily limit on ${str(data.day) ?? "the next day"}`, tone: "bad" };
    case "penalty_cancelled":
      return info(`An admin took back the ${str(data.type) === "restricted_day" ? "restricted day" : "time penalty"} for ${str(data.day) ?? "that day"}`);
    case "token_rotated":
      return info(data.serverChanged === true ? "The nightly token rotation ran, and the Server's address changed" : "The nightly token rotation ran");
    case "live_connected":
      return quiet(data.replacedPrevious === true ? "The device connected, taking over from an older connection" : "The device connected to the Server");
    case "live_disconnected": {
      const cause = str(data.cause);
      const why = cause === "replaced" ? "A newer connection took over" : cause === "no_pong" ? "The device stopped answering the Server's pings" : cause === "lost" ? "The connection was lost with no goodbye (the network, or the Guard's process)" : cause === "removed" ? "The Server dropped it (removed)" : "The connection was closed";
      return quiet(`${why}${num(data.upMs) !== undefined ? `, after ${duration(data.upMs as number)} connected` : ""}`);
    }
    case "live_refused": {
      const action = str(data.action);
      const name = action === "find_it" ? "Find it" : action === "screenshot" ? "Screenshot" : (action ?? "A live action").replace(/_/g, " ");
      const seen = num(data.lastSeenMs);
      return { label, summary: `${name} ${str(data.reason) === "timeout" ? "was sent but not answered in time" : "was refused: the device had no live connection"}${seen !== undefined ? ` (last heard from ${duration(seen)} before)` : ""}`, tone: "bad" };
    }
    case "live_opened": {
      const fails = num(data.afterFailures);
      return quiet(`The live channel opened${fails ? ` after ${fails} failed ${fails === 1 ? "try" : "tries"}` : ""}${num(data.downMs) ? `, ${duration(data.downMs as number)} after it went down` : ""}`);
    }
    case "live_closed":
      return quiet(`The live channel closed after ${duration(num(data.upMs) ?? 0)}${num(data.code) !== undefined ? ` (code ${data.code}${str(data.reason) ? `, ${data.reason}` : ""})` : ""}`);
    case "live_failed":
      return quiet(`The live channel could not connect: ${str(data.error) ?? "unknown error"}${num(data.httpCode) ? ` (HTTP ${data.httpCode})` : ""}. Later tries in the same outage are not logged.`);
    case "service_started": {
      const bits = [
        data.screenOn === true ? "screen on" : data.screenOn === false ? "screen off" : undefined,
        data.doze === true ? "in Doze" : undefined,
        data.powerSave === true ? "power saving on" : undefined,
        data.batteryExempt === false ? "NOT exempt from battery optimization" : data.batteryExempt === true ? "exempt from battery optimization" : undefined,
        data.backgroundRestricted === true ? "background restricted" : undefined,
        str(data.standbyBucket) ? `standby bucket ${data.standbyBucket}` : undefined,
      ].filter(Boolean);
      return info(`The Guard service started (${(str(data.reason) ?? "unknown").replace(/_/g, " ")}), version ${num(data.version) ?? "?"}${bits.length ? `; ${bits.join(", ")}` : ""}`);
    }
    case "doze_changed":
      return quiet(data.idle === true ? "The device went into Doze" : "The device left Doze");
    case "power_save_changed":
      return quiet(data.on === true ? "Power saving turned on" : "Power saving turned off");
    case "guard_update_committed":
      return info(`Version ${num(data.to) ?? "?"} was handed to Android to install (session ${num(data.sessionId) ?? "?"})`);
    case "guard_update_status":
      return info(`Android reported status ${num(data.status) ?? "?"} for the update${str(data.message) ? `: ${data.message}` : ""}`);
    case "guard_update_session":
      return quiet(`Install session ${num(data.sessionId) ?? "?"}: ${str(data.event) ?? "changed"}${data.success === true ? " (success)" : data.success === false ? " (failed)" : ""}`);
    case "guard_update":
      return info(`Installing Guard version ${num(data.to) ?? "?"}${num(data.from) !== undefined ? ` over version ${data.from}` : ""}`);
    case "guard_updated":
      return info(`Guard updated to version ${num(data.version) ?? "?"}`);
    case "guard_update_failed":
      return { label, summary: `The update to Guard version ${num(data.to) ?? "?"} did not install${str(data.reason) ? `: ${data.reason}` : ""}`, tone: "bad" };
    case "flags_dismissed": {
      const kinds = Array.isArray(data.kinds) ? data.kinds.filter((k): k is string => typeof k === "string").map((k) => k.replace(/_/g, " ")).join(", ") : "";
      return { label, summary: `An admin dismissed ${num(data.count) ?? "some"} log chain problem${num(data.count) === 1 ? "" : "s"}${kinds ? ` (${kinds})` : ""}. The entries and the flags are kept.`, tone: "info" };
    }
    case "command_ack": {
      const status = str(data.status);
      const what = (str(data.type) ?? "command").replace(/_/g, " ");
      const detail = str(data.detail) ? `: ${data.detail}` : "";
      return { label, summary: status === "done" ? `Ran ${what}${detail}` : `${what} ${status ?? "had no result"}${detail}`, tone: status === "done" ? "info" : "bad" };
    }
    case "grant": {
      const who = pkg ? app(pkg) : "An app";
      const minutes = num(data.minutes) ?? 0;
      const action = str(data.action);
      if (action === "start") return info(`${who} allowed for ${minutes} min`);
      if (action === "extend") return info(`${who} extended by ${minutes} min`);
      if (action === "revoke") return info(`${who} grant ended early`);
      break;
    }
    case "rule_blocked": {
      const why = RULE_REASONS[str(data.reason) ?? ""] ?? "a rule";
      return info(`${pkg ? app(pkg) : "An app"} blocked by ${why}`);
    }
    case "volume_clamped": {
      const more = num(data.more) ?? 0;
      const where = data.headphones === true ? " on headphones" : "";
      return info(`Media volume lowered from ${num(data.fromPercent) ?? "?"}% to ${num(data.toPercent) ?? "?"}%${where} (cap ${num(data.capPercent) ?? "?"}%)${more > 0 ? `, and ${more} more time${more === 1 ? "" : "s"} within 30 s` : ""}`);
    }
    case "installs_override":
      return info(`Block installs lifted from the PIN screen for ${duration(num(data.durationMs) ?? 0)}`);
    case "tamper": {
      const kind = str(data.kind) ?? "";
      return { label, summary: TAMPER[kind]?.(data, app) ?? pairs(data), tone: "bad" };
    }
  }
  return { label, summary: pairs(data), tone: "quiet" };
}

function pairs(data: Data): string {
  return Object.entries(data).map(([k, v]) => `${k}: ${typeof v === "object" ? JSON.stringify(v) : String(v)}`).join(" · ");
}
