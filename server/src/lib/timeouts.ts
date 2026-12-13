// Timeouts: the whole device locked, started and ended by an admin. The Server holds which devices are in one and puts
// it in their policy bundle, so a Guard keeps to it offline and after a restart. What a timeout does on the device is
// policy (`timeout` in the shared and User documents).
import { and, eq, isNull } from "drizzle-orm";
import { randomUUID } from "node:crypto";
import type { Db } from "@/db";
import { devices } from "@/db/schema";
import { notifyPolicyChanged } from "./live";
import { mergePolicy } from "./merge";
import { bumpUserBundle, getSharedPolicy, getUserPolicy } from "./policies";
import { serverLog } from "./remove-device";

export const MAX_TIMEOUT_MINUTES = 24 * 60;

/** What a device is told and what the panel shows. `endsAt` null: until it is ended. */
export interface TimeoutState {
  id: string;
  startsAt: number;
  endsAt: number | null;
}

/** Which devices a request is about: all of a User's, or one. */
export type TimeoutTarget = { userId: string } | { deviceId: string };

type Row = typeof devices.$inferSelect;

/** The timeout that is on for a device row, or null when there is none or its time has run out. */
export function timeoutOf(d: Pick<Row, "timeoutId" | "timeoutStartsAt" | "timeoutEndsAt">, now = Date.now()): TimeoutState | null {
  if (d.timeoutId === null || d.timeoutStartsAt === null) return null;
  if (d.timeoutEndsAt !== null && d.timeoutEndsAt <= now) return null;
  return { id: d.timeoutId, startsAt: d.timeoutStartsAt, endsAt: d.timeoutEndsAt };
}

export const deviceTimeout = (db: Db, deviceId: string, now = Date.now()) => {
  const row = db.select().from(devices).where(eq(devices.id, deviceId)).get();
  return row ? timeoutOf(row, now) : null;
};

export const canTimeout = (d: Pick<Row, "features">) => (JSON.parse(d.features) as string[]).includes("timeout");

function targetRows(db: Db, target: TimeoutTarget): Row[] {
  const match = "userId" in target ? eq(devices.userId, target.userId) : eq(devices.id, target.deviceId);
  return db.select().from(devices).where(and(isNull(devices.removedAt), match)).all();
}

/** Gives the Users of these devices a new bundle version and tells their online devices to pull it. */
function publish(db: Db, rows: Row[]) {
  for (const userId of new Set(rows.map((d) => d.userId))) {
    bumpUserBundle(db, userId);
    notifyPolicyChanged(db, userId);
  }
}

export interface TimeoutResult {
  /** The devices it was done to. */
  done: Row[];
  /** Devices asked for that cannot do a timeout: their Guard is too old. */
  unable: Row[];
}

/**
 * Starts a timeout, replacing one that is already on. [minutes] null lasts until it is ended. Each device warns for as
 * long as its User's policy says before it locks, and the minutes are counted from there.
 */
export function startTimeout(db: Db, target: TimeoutTarget, minutes: number | null, now = Date.now()): TimeoutResult {
  const rows = targetRows(db, target);
  const done = rows.filter(canTimeout);
  const shared = getSharedPolicy(db);
  for (const d of done) {
    const user = getUserPolicy(db, d.userId);
    // A device that is already locked stays locked: a warning would let it go until the new one began.
    const current = timeoutOf(d, now);
    const warnMinutes = user && !(current && current.startsAt <= now) ? mergePolicy(shared, user).timeout.warnMinutes : 0;
    const startsAt = now + warnMinutes * 60_000;
    db.update(devices).set({ timeoutId: randomUUID(), timeoutStartsAt: startsAt, timeoutEndsAt: minutes === null ? null : startsAt + minutes * 60_000 })
      .where(eq(devices.id, d.id)).run();
    serverLog(db, d.id, "timeout_started", { ...(minutes !== null && { minutes }), ...(warnMinutes > 0 && { warnMinutes }) }, now);
  }
  publish(db, done);
  return { done, unable: rows.filter((d) => !canTimeout(d)) };
}

/** Makes the timed timeouts that are on longer. One with no end has nothing to add to. */
export function extendTimeout(db: Db, target: TimeoutTarget, minutes: number, now = Date.now()): TimeoutResult {
  const done = targetRows(db, target).filter((d) => timeoutOf(d, now)?.endsAt != null);
  for (const d of done) {
    db.update(devices).set({ timeoutEndsAt: d.timeoutEndsAt! + minutes * 60_000 }).where(eq(devices.id, d.id)).run();
    serverLog(db, d.id, "timeout_started", { minutes, extended: true }, now);
  }
  publish(db, done);
  return { done, unable: [] };
}

const CLEARED = { timeoutId: null, timeoutStartsAt: null, timeoutEndsAt: null };

/** Ends the timeouts that are on. An offline device hears of it when it reconnects. */
export function endTimeout(db: Db, target: TimeoutTarget, now = Date.now()): TimeoutResult {
  const done = targetRows(db, target).filter((d) => timeoutOf(d, now) !== null);
  for (const d of done) {
    db.update(devices).set(CLEARED).where(eq(devices.id, d.id)).run();
    serverLog(db, d.id, "timeout_ended", { by: "admin" }, now);
  }
  publish(db, done);
  return { done, unable: [] };
}

/**
 * The device says its PIN ended the timeout [id]. A newer one, started since, stays. True when something changed.
 * The Guard logs this itself.
 */
export function dismissTimeout(db: Db, deviceId: string, id: string): boolean {
  const row = db.select().from(devices).where(eq(devices.id, deviceId)).get();
  if (!row || row.timeoutId !== id) return false;
  db.update(devices).set(CLEARED).where(eq(devices.id, deviceId)).run();
  bumpUserBundle(db, row.userId);
  return true;
}
