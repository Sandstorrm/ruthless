// Wall-clock arithmetic in the Server's time zone setting (Settings > Server). Docking deadlines and the nightly token
// rotation are times of day, and the Server itself runs in UTC, so it needs the family's zone. The Guard uses its own
// zone for counting days; the two have to agree.
import type { Db } from "@/db";
import { getSetting, setSetting } from "./settings";

export const TIME_ZONE_KEY = "time_zone";

/** True for an IANA zone name this runtime knows ("Europe/London"). */
export function isValidZone(zone: string): boolean {
  try {
    new Intl.DateTimeFormat("en-US", { timeZone: zone });
    return true;
  } catch {
    return false;
  }
}

/** The setting, or the zone the process runs in (UTC in a container) until one is chosen. */
export function getTimeZone(db: Db): string {
  const saved = getSetting(db, TIME_ZONE_KEY);
  return saved && isValidZone(saved) ? saved : Intl.DateTimeFormat().resolvedOptions().timeZone;
}

export function setTimeZone(db: Db, zone: string): void {
  setSetting(db, TIME_ZONE_KEY, zone);
}

export interface Ymd { y: number; m: number; d: number }

interface Parts extends Ymd { h: number; mi: number }

const formats = new Map<string, Intl.DateTimeFormat>();

/** The wall clock in [zone] at [ms]. */
export function localParts(ms: number, zone: string): Parts {
  let f = formats.get(zone);
  if (!f) {
    f = new Intl.DateTimeFormat("en-US", { timeZone: zone, hourCycle: "h23", year: "numeric", month: "numeric", day: "numeric", hour: "numeric", minute: "numeric" });
    formats.set(zone, f);
  }
  const p = Object.fromEntries(f.formatToParts(ms).map((x) => [x.type, Number(x.value)]));
  return { y: p.year, m: p.month, d: p.day, h: p.hour, mi: p.minute };
}

export const addDays = ({ y, m, d }: Ymd, n: number): Ymd => {
  const t = new Date(Date.UTC(y, m - 1, d + n));
  return { y: t.getUTCFullYear(), m: t.getUTCMonth() + 1, d: t.getUTCDate() };
};

export const ymdString = ({ y, m, d }: Ymd) => `${String(y).padStart(4, "0")}-${String(m).padStart(2, "0")}-${String(d).padStart(2, "0")}`;

/** "HH:mm" to minutes after midnight. */
export const minutesOf = (hm: string) => Number(hm.slice(0, 2)) * 60 + Number(hm.slice(3, 5));

/** The moment the wall clock in [zone] reads [hm] on [date]. In the hour a clock change skips, the time after the change. */
export function zonedMoment(zone: string, date: Ymd, hm: string): number {
  const wall = Date.UTC(date.y, date.m - 1, date.d, 0, minutesOf(hm));
  let guess = wall;
  // The offset depends on the moment, so settle on it in two steps.
  for (let i = 0; i < 2; i++) {
    const p = localParts(guess, zone);
    guess += wall - Date.UTC(p.y, p.m - 1, p.d, p.h, p.mi);
  }
  return guess;
}

/** The counting day [ms] falls in, named by the date it started on, for a day that starts at [reset] ("04:00") in [zone]. Same as the Guard's `dayKey`. */
export function dayKeyAt(ms: number, zone: string, reset: string): string {
  const p = localParts(ms, zone);
  const date = p.h * 60 + p.mi < minutesOf(reset) ? addDays(p, -1) : p;
  return ymdString(date);
}

/** The latest moment at or before [ms] when the wall clock in [zone] read [hm]. */
export function latestAt(ms: number, zone: string, hm: string): number {
  const today = localParts(ms, zone);
  const t = zonedMoment(zone, today, hm);
  return t <= ms ? t : zonedMoment(zone, addDays(today, -1), hm);
}
