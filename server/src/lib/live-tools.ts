// Live tools (spec: Features > Live tools): a screenshot on demand, the current app, and the find-it sound.
// A screenshot is handed from the Guard to the panel through memory and never stored.
import { and, eq } from "drizzle-orm";
import type { Db } from "@/db";
import { commands, devices } from "@/db/schema";
import { dispatchCommand, isLive } from "./live";
import { serverLog } from "./remove-device";

/** The most a screenshot upload may be. The Guard sends a scaled JPEG, far below this. */
export const MAX_SCREENSHOT_BYTES = 4 * 1024 * 1024;
/** A screenshot nobody collected is dropped after this long. */
const SCREENSHOT_TTL_MS = 60_000;
/** How long the panel waits for the Guard to answer a live command. */
export const LIVE_WAIT_MS = 12_000;

// On globalThis: the Guard's upload and the panel's request are bundled apart, and a plain module variable was one Map for
// each, so the picture never reached the panel.
const g = globalThis as unknown as { __ruthlessScreenshots?: Map<string, { bytes: Buffer; at: number }> };
const held = (g.__ruthlessScreenshots ??= new Map());

const sweep = (now: number) => {
  for (const [id, s] of held) if (now - s.at > SCREENSHOT_TTL_MS) held.delete(id);
};

/** Keeps an uploaded screenshot for the panel to collect. False unless the command is a pending screenshot of this device. */
export function holdScreenshot(db: Db, deviceId: string, commandId: string, bytes: Buffer, now = Date.now()): boolean {
  sweep(now);
  const c = db.select({ type: commands.type, status: commands.status }).from(commands)
    .where(and(eq(commands.id, commandId), eq(commands.deviceId, deviceId))).get();
  if (!c || c.type !== "screenshot" || c.status !== "pending") return false;
  held.set(commandId, { bytes, at: now });
  return true;
}

/** Hands over a held screenshot, once. */
export function takeScreenshot(commandId: string): Buffer | null {
  const s = held.get(commandId);
  held.delete(commandId);
  return s?.bytes ?? null;
}

const sleep = (ms: number) => new Promise((r) => setTimeout(r, ms));

/** The panel asks for the app in front every few seconds while a dialog is open; those are not worth a log entry each. */
const QUIET_TYPES = new Set(["current_app"]);
/** One refusal of a kind per device per half minute, so a button pressed again and again writes one line. */
const REFUSED_EVERY_MS = 30_000;
const lastRefused = new Map<string, number>();

/**
 * Writes down that a live action was turned away (`live_refused`), with how long ago the device was last seen: the
 * panel's badge and this refusal can disagree, and this is what shows it. Outside the hash chain, like the server's other entries.
 */
function noteRefused(db: Db, deviceId: string, type: string, reason: "offline" | "timeout", now = Date.now()): void {
  if (QUIET_TYPES.has(type)) return;
  const key = `${deviceId}/${type}/${reason}`;
  if (now - (lastRefused.get(key) ?? 0) < REFUSED_EVERY_MS) return;
  lastRefused.set(key, now);
  try {
    const seen = db.select({ at: devices.lastSeenAt }).from(devices).where(eq(devices.id, deviceId)).get()?.at ?? null;
    serverLog(db, deviceId, "live_refused", { action: type, reason, lastSeenMs: seen === null ? null : Math.max(0, now - seen) }, now);
  } catch (e) {
    console.warn("Could not log live_refused", e);
  }
}

export type LiveResult = { ok: true; detail: string | null; commandId: string } | { ok: false; reason: "offline" | "not_found" | "timeout" | "refused" | "failed"; detail: string | null };

/**
 * Sends a live command and waits for its ack. A live action is only worth running now, so an offline device is
 * refused rather than queued, and the command expires with the wait.
 */
export async function runLive(db: Db, deviceId: string, input: { type: string; params?: Record<string, unknown> }, waitMs = LIVE_WAIT_MS): Promise<LiveResult> {
  if (!isLive(deviceId)) {
    noteRefused(db, deviceId, input.type, "offline");
    return { ok: false, reason: "offline", detail: null };
  }
  const command = dispatchCommand(db, deviceId, { ...input, expiresAt: Date.now() + waitMs });
  if (!command) return { ok: false, reason: "not_found", detail: null };
  const until = Date.now() + waitMs;
  for (;;) {
    const row = db.select({ status: commands.status, detail: commands.detail }).from(commands).where(eq(commands.id, command.id)).get();
    if (row && row.status !== "pending") {
      if (row.status === "done") return { ok: true, detail: row.detail, commandId: command.id };
      return { ok: false, reason: row.status === "rejected" ? "refused" : "failed", detail: row.detail };
    }
    if (Date.now() >= until) {
      noteRefused(db, deviceId, input.type, "timeout");
      return { ok: false, reason: "timeout", detail: null };
    }
    await sleep(150);
  }
}

/** What `current_app` reports in its ack detail: the foreground app, or null (the home screen, or the screen is off). */
export type CurrentApp = { app: string | null; label?: string; screenOn?: boolean };

export function parseCurrentApp(detail: string | null): CurrentApp {
  try {
    const v = JSON.parse(detail ?? "");
    if (v && typeof v === "object") return { app: typeof v.app === "string" ? v.app : null, ...(typeof v.label === "string" && { label: v.label }), ...(typeof v.screenOn === "boolean" && { screenOn: v.screenOn }) };
  } catch { /* not JSON: fall through */ }
  return { app: null };
}
