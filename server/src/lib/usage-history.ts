// A User's time in apps over every day there is, and hour by hour for one of them, for the Usage chart. Built from the
// `app_usage` entries of their devices' logs (one per foreground session), so it reaches back as far as the logs do. The
// entries arrive a few minutes behind, so today's live totals come from what the devices report (lib/timers.ts).
import { and, eq, isNull } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, logEntries } from "@/db/schema";
import { mergePolicy } from "./merge";
import { getSharedPolicy, getUserPolicy } from "./policies";
import { addDays, dayKeyAt, getTimeZone, ymdString, zonedMoment, type Ymd } from "./zone-time";

const HOUR = 3_600_000;
/** The chart never shows fewer days than this, so a new User's is not one lonely bar. */
const LEAST_DAYS = 7;

export interface UsageHistory {
  /** The counting day it is now (`YYYY-MM-DD`). */
  today: string;
  /** When a counting day starts ("04:00"): the first hour of a day's chart. */
  reset: string;
  /** Every day from the first with usage up to today, none skipped: per app, the time in it. */
  days: { day: string; apps: Record<string, number> }[];
}

interface Session { app: string; start: number; end: number; /** Time counted per millisecond of the stretch: 1, or less. */ share: number }

const ymd = (day: string): Ymd => {
  const [y, m, d] = day.split("-").map(Number);
  return { y, m, d };
};

/** The User's foreground sessions, on every device they have. */
function sessions(db: Db, userId: string): Session[] {
  const rows = db.select({ data: logEntries.data }).from(logEntries).innerJoin(devices, eq(devices.id, logEntries.deviceId))
    .where(and(eq(devices.userId, userId), isNull(devices.removedAt), eq(logEntries.type, "app_usage"))).all();
  return rows.flatMap(({ data }) => {
    const d = JSON.parse(data) as { package?: unknown; startTs?: unknown; endTs?: unknown; durationMs?: unknown };
    if (typeof d.package !== "string" || typeof d.startTs !== "number" || typeof d.endTs !== "number" || d.endTs <= d.startTs) return [];
    const counted = typeof d.durationMs === "number" ? Math.max(0, d.durationMs) : d.endTs - d.startTs;
    return [{ app: d.package, start: d.startTs, end: d.endTs, share: Math.min(1, counted / (d.endTs - d.startTs)) }];
  });
}

const clock = (db: Db, userId: string) => {
  const user = getUserPolicy(db, userId);
  const shared = getSharedPolicy(db);
  return { zone: getTimeZone(db), reset: (user ? mergePolicy(shared, user) : shared).dailyResetTime ?? "04:00" };
};

const add = (into: Record<string, number>, app: string, ms: number) => { into[app] = (into[app] ?? 0) + Math.round(ms); };

export function usageHistory(db: Db, userId: string, now = Date.now()): UsageHistory {
  const { zone, reset } = clock(db, userId);
  const today = dayKeyAt(now, zone, reset);
  const totals = new Map<string, Record<string, number>>();
  for (const s of sessions(db, userId)) {
    // Cut where a day ends, for one that runs on past the reset.
    for (let from = s.start; from < s.end;) {
      const day = dayKeyAt(from, zone, reset);
      const to = Math.min(s.end, Math.max(from + 1, zonedMoment(zone, addDays(ymd(day), 1), reset)));
      if (!totals.has(day)) totals.set(day, {});
      add(totals.get(day)!, s.app, (to - from) * s.share);
      from = to;
    }
  }
  const earliest = ymdString(addDays(ymd(today), 1 - LEAST_DAYS));
  const first = [...totals.keys(), earliest].sort()[0];
  const days: UsageHistory["days"] = [];
  for (let day = first; day <= today; day = ymdString(addDays(ymd(day), 1))) days.push({ day, apps: totals.get(day) ?? {} });
  return { today, reset, days };
}

/** One day hour by hour, from its reset: 24 of them (23 or 25 on a day the clocks change). */
export function usageHours(db: Db, userId: string, day: string): Record<string, number>[] {
  const { zone, reset } = clock(db, userId);
  const start = zonedMoment(zone, ymd(day), reset);
  const end = zonedMoment(zone, addDays(ymd(day), 1), reset);
  const hours: Record<string, number>[] = Array.from({ length: Math.ceil((end - start) / HOUR) }, () => ({}));
  for (const s of sessions(db, userId)) {
    for (let i = Math.max(0, Math.floor((s.start - start) / HOUR)); i < hours.length && start + i * HOUR < s.end; i++) {
      const ms = Math.min(s.end, end, start + (i + 1) * HOUR) - Math.max(s.start, start + i * HOUR);
      if (ms > 0) add(hours[i], s.app, ms * s.share);
    }
  }
  return hours;
}
