// Live tools (spec: Features > Live tools): a screenshot on demand, the current app, and the find-it sound.
// A screenshot is handed from the Guard to the panel through memory and never stored.
import { and, eq } from "drizzle-orm";
import type { Db } from "@/db";
import { commands } from "@/db/schema";
import { dispatchCommand, isLive } from "./live";

/** The most a screenshot upload may be. The Guard sends a scaled JPEG, far below this. */
export const MAX_SCREENSHOT_BYTES = 4 * 1024 * 1024;
/** A screenshot nobody collected is dropped after this long. */
const SCREENSHOT_TTL_MS = 60_000;
/** How long the panel waits for the Guard to answer a live command. */
export const LIVE_WAIT_MS = 12_000;

const held = new Map<string, { bytes: Buffer; at: number }>();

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

export type LiveResult = { ok: true; detail: string | null; commandId: string } | { ok: false; reason: "offline" | "not_found" | "timeout" | "refused" | "failed"; detail: string | null };

/**
 * Sends a live command and waits for its ack. A live action is only worth running now, so an offline device is
 * refused rather than queued, and the command expires with the wait.
 */
export async function runLive(db: Db, deviceId: string, input: { type: string; params?: Record<string, unknown> }, waitMs = LIVE_WAIT_MS): Promise<LiveResult> {
  if (!isLive(deviceId)) return { ok: false, reason: "offline", detail: null };
  const command = dispatchCommand(db, deviceId, { ...input, expiresAt: Date.now() + waitMs });
  if (!command) return { ok: false, reason: "not_found", detail: null };
  const until = Date.now() + waitMs;
  for (;;) {
    const row = db.select({ status: commands.status, detail: commands.detail }).from(commands).where(eq(commands.id, command.id)).get();
    if (row && row.status !== "pending") {
      if (row.status === "done") return { ok: true, detail: row.detail, commandId: command.id };
      return { ok: false, reason: row.status === "rejected" ? "refused" : "failed", detail: row.detail };
    }
    if (Date.now() >= until) return { ok: false, reason: "timeout", detail: null };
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
