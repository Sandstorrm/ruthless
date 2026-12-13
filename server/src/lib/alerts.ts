// Alerts for the admin (spec: Home Assistant > admin alerts; Provisioning flow; Screens > Logs). Something the admin should hear
// about: a tablet that was not docked, a tamper sign, a chain problem in the logs, a tablet to set up or to clear of
// accounts, a device that has been gone a long time. They are derived from what the Server already records (log entries,
// docking checks, Dock reports) and raised once, in the place where that is written today.
//
// An alert is stored (history, `GET /api/admin/alerts`) and handed to every listener (`onAlert`). The listener is what
// the Admin app's stream (`/api/admin/alerts/stream`) hangs on, and what the Home Assistant adapter (plan step 19) or any
// other notifier (ntfy, Discord, email) can hang on later: a source of alerts, with the delivery left to whoever listens.
import { and, desc, eq, gt, isNull, lt, sql } from "drizzle-orm";
import type { Db } from "@/db";
import { alerts, devices, users } from "@/db/schema";
import { needText, type TabletNeed } from "./dock-need";

export type AlertCategory = "docking" | "tamper" | "logs" | "setup" | "connection";

/** What can be raised, and the category the Admin app files each under (one notification channel and one switch per category). */
export const ALERT_KINDS = {
  /** A device missed a docking deadline; carries the penalty it earned, when there is one. */
  docking_missed: "docking",
  /** The Guard logged a tamper entry. */
  tamper: "tamper",
  /** An upload broke the log chain (gap, bad hash, bad previous hash, clock moved back). */
  log_chain: "logs",
  /** A Dock sees a tablet that needs the "Set up tablet" button (new, or known but wiped). */
  tablet_new: "setup",
  /** A tablet has accounts signed in, so provisioning stops until they are cleared. */
  tablet_accounts: "setup",
  tablet_notice: "setup",
  /** A device has not been seen for a long time. */
  device_offline: "connection",
} as const satisfies Record<string, AlertCategory>;

export type AlertKind = keyof typeof ALERT_KINDS;

export interface Alert {
  /** Increases with every alert; the stream's event id. */
  id: number;
  kind: AlertKind;
  category: AlertCategory;
  title: string;
  text: string;
  userId: string | null;
  deviceId: string | null;
  dockId: string | null;
  /** Epoch ms. */
  createdAt: number;
  /** What the kind adds: `tamperKind`, `penalty`, `serial`, `flags` and so on. */
  data: Record<string, unknown>;
}

export interface AlertInput {
  kind: AlertKind;
  title: string;
  text: string;
  userId?: string | null;
  deviceId?: string | null;
  dockId?: string | null;
  data?: Record<string, unknown>;
  /** Identifies the cause. Raising the same key again within `windowMs` is skipped. */
  dedupeKey: string;
  /** How long the same cause stays one alert. Default: 10 minutes. `Infinity` for once ever. */
  windowMs?: number;
}

export const DEFAULT_WINDOW_MS = 10 * 60 * 1000;
const KEEP_DAYS = 90;

// ----- listeners -----

type Listener = (alert: Alert) => void;
// Kept on globalThis because Next may load this module more than once (as panel-events does).
const g = globalThis as unknown as { __ruthlessAlertListeners?: Set<Listener> };
const listeners = () => (g.__ruthlessAlertListeners ??= new Set());

/** Calls `fn` with every alert raised from now on, until the returned function is called. */
export function onAlert(fn: Listener): () => void {
  listeners().add(fn);
  return () => void listeners().delete(fn);
}

function publish(alert: Alert): void {
  for (const fn of [...listeners()]) {
    try {
      fn(alert);
    } catch {
      listeners().delete(fn); // A listener that throws is dropped, as in panel-events.
    }
  }
}

// ----- store -----

function toAlert(r: typeof alerts.$inferSelect): Alert {
  const kind = r.kind as AlertKind;
  let data: Record<string, unknown> = {};
  try {
    data = JSON.parse(r.data) as Record<string, unknown>;
  } catch {
    // Keep {}.
  }
  return {
    id: r.id, kind, category: ALERT_KINDS[kind] ?? "setup", title: r.title, text: r.text,
    userId: r.userId, deviceId: r.deviceId, dockId: r.dockId, createdAt: r.createdAt, data,
  };
}

/**
 * Stores an alert and passes it to the listeners. Returns null when the same cause (`dedupeKey`) was already raised within
 * its window. Never throws: a failure to alert must not break the write it hangs on (a log upload, a Dock report).
 */
export function raiseAlert(db: Db, input: AlertInput, now = Date.now()): Alert | null {
  try {
    const window = input.windowMs ?? DEFAULT_WINDOW_MS;
    const recent = db.select({ id: alerts.id }).from(alerts)
      .where(and(eq(alerts.dedupeKey, input.dedupeKey), Number.isFinite(window) ? gt(alerts.createdAt, now - window) : undefined))
      .limit(1).get();
    if (recent) return null;
    const row = db.insert(alerts).values({
      kind: input.kind, title: input.title, text: input.text, userId: input.userId ?? null, deviceId: input.deviceId ?? null,
      dockId: input.dockId ?? null, data: JSON.stringify(input.data ?? {}), dedupeKey: input.dedupeKey, createdAt: now,
    }).returning().get();
    const alert = toAlert(row);
    publish(alert);
    return alert;
  } catch (e) {
    console.error("[ruthless] Raising an alert failed", e);
    return null;
  }
}

/** Alerts with an id above `since` (default: the newest `limit`), oldest first. */
export function listAlerts(db: Db, q: { since?: number; limit?: number } = {}): Alert[] {
  const limit = Math.min(Math.max(q.limit ?? 50, 1), 500);
  if (q.since !== undefined) return db.select().from(alerts).where(gt(alerts.id, q.since)).orderBy(alerts.id).limit(limit).all().map(toAlert);
  return db.select().from(alerts).orderBy(desc(alerts.id)).limit(limit).all().map(toAlert).reverse();
}

/** The id of the newest alert, 0 when there is none. */
export function latestAlertId(db: Db): number {
  return db.select({ n: sql<number>`coalesce(max(${alerts.id}), 0)` }).from(alerts).get()?.n ?? 0;
}

/** Retention: alerts older than 90 days. Returns how many went. */
export function deleteOldAlerts(db: Db, now = Date.now()): number {
  return db.delete(alerts).where(lt(alerts.createdAt, now - KEEP_DAYS * 24 * 60 * 60 * 1000)).run().changes;
}

// ----- who it is about -----

/** "Galaxy Tab (Anna)": a device with its User, for the sentence of an alert. */
export function deviceLabel(db: Db, deviceId: string): { userId: string | null; label: string } {
  const r = db.select({ name: devices.name, userId: devices.userId, user: users.name }).from(devices)
    .leftJoin(users, eq(users.id, devices.userId)).where(eq(devices.id, deviceId)).get();
  return r ? { userId: r.userId, label: r.user ? `${r.name} (${r.user})` : r.name } : { userId: null, label: "A device" };
}

// ----- derived from what the Server records -----

const minutes = (ms: number) => Math.max(1, Math.round(ms / 60_000));
const str = (v: unknown) => (typeof v === "string" ? v : undefined);
const num = (v: unknown) => (typeof v === "number" ? v : undefined);

/** The sentence for a `tamper` log entry (schema/LOGS.md lists the kinds). */
export function tamperText(data: Record<string, unknown>): string {
  const kind = str(data.kind) ?? "unknown";
  switch (kind) {
    case "time_changed": return `The clock was changed by ${minutes(Math.abs(num(data.deltaMs) ?? 0))} min.`;
    case "usb_debugging_changed": return `USB debugging was turned ${data.enabled === true ? "on" : "off"}.`;
    case "user_count_changed": return `A user was added or removed (${num(data.previous) ?? "?"} to ${num(data.count) ?? "?"}).`;
    case "boots_without_guard": return `The device restarted ${num(data.missed) ?? "more than once"} time(s) without the Guard noticing. Safe mode, or the Guard was stopped.`;
    case "blocked_app_foreground": return `${str(data.package) ?? "A blocked app"} came to the front although it is blocked (${str(data.reason)?.replace(/_/g, " ") ?? "policy"}).`;
    case "guard_gap": return `The Guard stopped logging for ${minutes(num(data.gapMs) ?? 0)} min.`;
    case "admin_disabled": return "The Guard's device admin was disabled.";
    default: return `Tamper sign: ${kind.replace(/_/g, " ")}.`;
  }
}

/**
 * Raises an alert for each tamper entry in `entries` (the ones an upload stored) and one for the chain problems it found.
 * Tamper of the same kind and package on a device is one alert for 10 minutes, so a bouncing app is one notification.
 */
export function alertsForUpload(
  db: Db, deviceId: string,
  stored: { seq: number; type: string; data: Record<string, unknown> }[],
  flagged: { kind: string; seq: number }[],
  now = Date.now(),
): Alert[] {
  const out: Alert[] = [];
  const { userId, label } = deviceLabel(db, deviceId);
  for (const e of stored) {
    if (e.type !== "tamper") continue;
    const kind = str(e.data.kind) ?? "unknown";
    const a = raiseAlert(db, {
      kind: "tamper", title: "Tamper sign", text: `${label}: ${tamperText(e.data)}`, userId, deviceId,
      data: { tamperKind: kind, seq: e.seq, ...(str(e.data.package) && { package: e.data.package }) },
      dedupeKey: `tamper:${deviceId}:${kind}:${str(e.data.package) ?? ""}`,
    }, now);
    if (a) out.push(a);
  }
  if (flagged.length > 0) {
    const kinds = [...new Set(flagged.map((f) => f.kind))];
    const a = raiseAlert(db, {
      kind: "log_chain", title: "Log chain problem",
      text: `${label}: ${flagged.length} problem${flagged.length === 1 ? "" : "s"} in the log chain (${kinds.map((k) => k.replace(/_/g, " ")).join(", ")}). Open Logs to look, or dismiss.`,
      userId, deviceId, data: { count: flagged.length, kinds },
      dedupeKey: `log_chain:${deviceId}`, windowMs: 60 * 60 * 1000,
    }, now);
    if (a) out.push(a);
  }
  return out;
}

/** The device missed a docking deadline (`checkDocking`). `penalty` says what it earned; null when the rule gave none (the miss is only logged). */
export function alertDockingMissed(
  db: Db, deviceId: string, rule: { id: string; deadline: string }, deadlineAt: number,
  penalty: { type: "subtract_time" | "restricted_day"; minutes?: number; day: string } | null, now = Date.now(),
): Alert | null {
  const { userId, label } = deviceLabel(db, deviceId);
  const penaltyText = !penalty ? "No penalty is set; the miss is only logged."
    : penalty.type === "restricted_day" ? `Penalty: a restricted day on ${penalty.day}.`
      : `Penalty: ${penalty.minutes ?? "?"} min off limited apps on ${penalty.day}.`;
  return raiseAlert(db, {
    kind: "docking_missed", title: "Not docked", text: `${label} was not docked at ${rule.deadline}. ${penaltyText}`,
    userId, deviceId, data: { ruleId: rule.id, deadlineAt, ...(penalty && { penalty }) },
    dedupeKey: `docking_missed:${deviceId}:${rule.id}:${deadlineAt}`, windowMs: Infinity,
  }, now);
}

/** What the Dock's tablets need, for the "Set up tablet" and "accounts" alerts. Called after every Dock report. */
export function alertsForDockTablets(
  db: Db, dock: { id: string; name: string },
  tablets: { serial: string; name: string | null; model: string | null; need: TabletNeed; accountTypes: string[] | null; known: { name: string; userId: string } | null; notice?: string | null }[],
  now = Date.now(),
): Alert[] {
  const out: Alert[] = [];
  for (const t of tablets) {
    const who = t.name || t.model || t.serial;
    let a: Alert | null = null;
    if (t.need === "new" || t.need === "reprovision") {
      a = raiseAlert(db, {
        kind: "tablet_new", title: t.need === "new" ? "Set up device" : "Set up device again",
        text: t.need === "new" ? `${who} is new on ${dock.name} and ready to set up.` : `${who} is known as ${t.known?.name ?? "a device"} but its Guard is gone. It is ready to set up again on ${dock.name}.`,
        userId: t.known?.userId ?? null, dockId: dock.id, data: { serial: t.serial, need: t.need },
        dedupeKey: `tablet_new:${t.serial}`, windowMs: 12 * 60 * 60 * 1000,
      }, now);
    } else if (t.need === "accounts") {
      a = raiseAlert(db, {
        kind: "tablet_accounts", title: "Device needs its accounts cleared", text: `${who} on ${dock.name}: ${needText("accounts", t.accountTypes)}`,
        userId: t.known?.userId ?? null, dockId: dock.id, data: { serial: t.serial, ...(t.accountTypes && { accountTypes: t.accountTypes }) },
        dedupeKey: `tablet_accounts:${t.serial}`, windowMs: 12 * 60 * 60 * 1000,
      }, now);
    }
    if (a) out.push(a);
    // What the Dock could not do itself. Once per device and cause, however often the Dock reports it.
    const b = t.notice ? raiseAlert(db, {
      kind: "tablet_notice", title: "Device needs you", text: `${t.known?.name ?? who} on ${dock.name}: ${t.notice}`,
      userId: t.known?.userId ?? null, dockId: dock.id, data: { serial: t.serial },
      dedupeKey: `tablet_notice:${t.serial}`, windowMs: 12 * 60 * 60 * 1000,
    }, now) : null;
    if (b) out.push(b);
  }
  return out;
}

/** A device that has not been seen for this long raises an alert (once per stretch of being away). */
export const OFFLINE_ALERT_MS = 24 * 60 * 60 * 1000;

/**
 * Raises an alert for each paired device that is not connected and was last seen over [OFFLINE_ALERT_MS] ago. The key holds
 * `lastSeenAt`, so a device is one alert per time it went away, not one per sweep. Run every minute.
 */
export function sweepOfflineDevices(db: Db, isLive: (deviceId: string) => boolean, now = Date.now()): Alert[] {
  const out: Alert[] = [];
  const rows = db.select({ id: devices.id, name: devices.name, userId: devices.userId, seen: devices.lastSeenAt, user: users.name }).from(devices)
    .leftJoin(users, eq(users.id, devices.userId))
    .where(and(isNull(devices.removedAt), isNull(devices.removalRequestedAt))).all();
  for (const d of rows) {
    if (d.seen === null || now - d.seen < OFFLINE_ALERT_MS || isLive(d.id)) continue;
    const days = Math.floor((now - d.seen) / OFFLINE_ALERT_MS);
    const a = raiseAlert(db, {
      kind: "device_offline", title: "Device offline",
      text: `${d.user ? `${d.name} (${d.user})` : d.name} has not been seen for ${days >= 2 ? `${days} days` : "a day"}.`,
      userId: d.userId, deviceId: d.id, data: { lastSeenAt: d.seen }, dedupeKey: `device_offline:${d.id}:${d.seen}`, windowMs: Infinity,
    }, now);
    if (a) out.push(a);
  }
  return out;
}
