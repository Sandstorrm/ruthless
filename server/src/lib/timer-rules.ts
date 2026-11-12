// How the policy editor's per-app timer settings map onto `rules` in the policy documents (schema/MERGE.md, RULES.md).
//
// Only the `daily_limit` and `schedule` rules are read and written here; rules of any other type pass through untouched.
//
// Shared policy: each app has at most one limit and any number of windows (schedules).
// A User: the limit is Default (follow the shared one), None (switch the shared one off) or a value of their own.
// Their own value reuses the shared rule's id, because a User rule replaces the shared rule with the same id, whereas a
// second rule would only add to it (the smallest limit wins). A shared window can be switched off for the User, and the User can add windows of their own.
import type { AppSettings, Rule } from "./merge";

export type WindowMode = "allow" | "block";

export interface Window {
  id: string;
  mode: WindowMode;
  /** ISO weekdays, 1 = Monday. */
  days: number[];
  from: string;
  to: string;
}

export interface AppTimers {
  /** Minutes per day. Absent: no limit. */
  limit?: number;
  windows: Window[];
}

export type UserLimit = { kind: "default" } | { kind: "none" } | { kind: "set"; minutes: number };

export interface UserAppTimers {
  limit: UserLimit;
  /** Ids of shared windows switched off for this User. */
  off: string[];
  /** The User's own windows. */
  own: Window[];
}

const LIMIT = "daily_limit";
const SCHEDULE = "schedule";
const managed = (r: Rule) => r.type === LIMIT || r.type === SCHEDULE;

export const limitId = (app: string) => `limit:${app}`;
export const newWindowId = (app: string) => `window:${app}:${Math.random().toString(36).slice(2, 8)}`;

const sortDays = (days: number[]) => [...new Set(days)].sort((a, b) => a - b);

function limitRule(id: string, app: string, minutes: number, enabled?: boolean): Rule {
  return { id, type: LIMIT, ...(enabled === false && { enabled: false }), params: { app, minutes } };
}

function windowRule(w: Window, app: string, enabled?: boolean): Rule {
  return { id: w.id, type: SCHEDULE, ...(enabled === false && { enabled: false }), params: { app, mode: w.mode, days: sortDays(w.days), from: w.from, to: w.to } };
}

function readWindow(r: Rule): { app: string; window: Window } | undefined {
  const p = r.params as { app?: unknown; mode?: unknown; days?: unknown; from?: unknown; to?: unknown };
  if (typeof p.app !== "string" || !Array.isArray(p.days) || typeof p.from !== "string" || typeof p.to !== "string") return undefined;
  return { app: p.app, window: { id: r.id, mode: p.mode === "block" ? "block" : "allow", days: sortDays(p.days as number[]), from: p.from, to: p.to } };
}

function readLimit(r: Rule): { app: string; minutes: number } | undefined {
  const p = r.params as { app?: unknown; minutes?: unknown };
  return typeof p.app === "string" && typeof p.minutes === "number" ? { app: p.app, minutes: p.minutes } : undefined;
}

/** The apps' timers in a rule list. Disabled rules are skipped. For the shared policy, and for the merged (effective) rules. */
export function timersFromRules(rules: Rule[]): Record<string, AppTimers> {
  const result: Record<string, AppTimers> = {};
  const of = (app: string) => (result[app] ??= { windows: [] });
  for (const r of rules) {
    if (r.enabled === false) continue;
    if (r.type === LIMIT) {
      const l = readLimit(r);
      if (l) of(l.app).limit = Math.min(of(l.app).limit ?? Infinity, l.minutes);
    } else if (r.type === SCHEDULE) {
      const w = readWindow(r);
      if (w) of(w.app).windows.push(w.window);
    }
  }
  return result;
}

/** [rules] with every limit and schedule replaced by [timers]. Other rules stay, in order; the new ones follow. */
export function rulesFromTimers(timers: Record<string, AppTimers>, rules: Rule[]): Rule[] {
  const generated = Object.keys(timers).sort().flatMap((app) => [
    ...(timers[app].limit !== undefined ? [limitRule(limitId(app), app, timers[app].limit)] : []),
    ...timers[app].windows.map((w) => windowRule(w, app)),
  ]);
  // Keep a rule's place when it is still there, so saving without a change does not reorder the document.
  const before = new Map(rules.map((r, i) => [r.id, i]));
  const ordered = generated.sort((a, b) => (before.get(a.id) ?? Infinity) - (before.get(b.id) ?? Infinity));
  return [...rules.filter((r) => !managed(r)), ...ordered];
}

/** A User's choices for each app, read from their rules against the shared ones. */
export function userTimersFromRules(user: Rule[], shared: Rule[]): Record<string, UserAppTimers> {
  const sharedLimits = sharedLimitsOf(shared);
  const sharedIds = new Set(shared.filter((r) => r.type === SCHEDULE).map((r) => r.id));
  const result: Record<string, UserAppTimers> = {};
  const of = (app: string) => (result[app] ??= { limit: { kind: "default" }, off: [], own: [] });
  for (const r of user) {
    if (r.type === LIMIT) {
      const l = readLimit(r);
      if (!l) continue;
      const s = sharedLimits[l.app];
      if (r.enabled === false) {
        if (s) of(l.app).limit = { kind: "none" };
      } else if (!s || s.minutes !== l.minutes) {
        of(l.app).limit = { kind: "set", minutes: l.minutes };
      }
    } else if (r.type === SCHEDULE) {
      const w = readWindow(r);
      if (!w) continue;
      if (sharedIds.has(r.id)) {
        if (r.enabled === false) of(w.app).off.push(r.id);
      } else if (r.enabled !== false) {
        of(w.app).own.push(w.window);
      }
    }
  }
  return result;
}

/** [user] with every limit and schedule replaced by what [timers] say. Choices that match the shared policy write nothing. */
export function userRulesFromTimers(timers: Record<string, UserAppTimers>, user: Rule[], shared: Rule[]): Rule[] {
  const sharedLimits = sharedLimitsOf(shared);
  const sharedWindows = new Map(shared.filter((r) => r.type === SCHEDULE).map((r) => [r.id, r]));
  const generated: Rule[] = [];
  for (const app of Object.keys(timers).sort()) {
    const t = timers[app];
    const s = sharedLimits[app];
    if (t.limit.kind === "none" && s) generated.push(limitRule(s.id, app, s.minutes, false));
    if (t.limit.kind === "set" && t.limit.minutes !== s?.minutes) generated.push(limitRule(s?.id ?? limitId(app), app, t.limit.minutes));
    for (const id of t.off) {
      const sw = sharedWindows.get(id);
      const w = sw && readWindow(sw);
      if (w) generated.push(windowRule(w.window, w.app, false));
    }
    for (const w of t.own) generated.push(windowRule(w, app));
  }
  const before = new Map(user.map((r, i) => [r.id, i]));
  generated.sort((a, b) => (before.get(a.id) ?? Infinity) - (before.get(b.id) ?? Infinity));
  return [...user.filter((r) => !managed(r)), ...generated];
}

function sharedLimitsOf(shared: Rule[]): Record<string, { id: string; minutes: number }> {
  const result: Record<string, { id: string; minutes: number }> = {};
  for (const r of shared) {
    if (r.type !== LIMIT || r.enabled === false) continue;
    const l = readLimit(r);
    if (l && !result[l.app]) result[l.app] = { id: r.id, minutes: l.minutes };
  }
  return result;
}

const DAY_NAMES = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];

/** "Mon–Fri", "Sat, Sun", "Every day". */
export function describeDays(days: number[]): string {
  const d = sortDays(days);
  if (d.length === 7) return "Every day";
  if (d.length > 2 && d.every((x, i) => i === 0 || x === d[i - 1] + 1)) return `${DAY_NAMES[d[0] - 1]}–${DAY_NAMES[d[d.length - 1] - 1]}`;
  return d.map((x) => DAY_NAMES[x - 1]).join(", ");
}

export const describeWindow = (w: Window) => `${w.mode === "block" ? "Blocked" : "Only"} ${describeDays(w.days)} ${w.from}–${w.to}`;

/** "30 min/day · Only Mon–Fri 15:00–18:00", or "No limits". */
export function describeTimers(t: AppTimers | undefined): string {
  if (!t) return "No limits";
  const parts = [...(t.limit !== undefined ? [t.limit === 0 ? "Blocked all day" : `${t.limit} min/day`] : []), ...t.windows.map(describeWindow)];
  return parts.length ? parts.join(" · ") : "No limits";
}

/** "15, 30, 60" as minutes. Anything that is not a whole number from 1 to 1440 is dropped, and repeats are removed. */
export function parseMinutes(text: string): number[] {
  const out: number[] = [];
  for (const part of text.split(/[\s,]+/)) {
    const n = Number(part);
    if (part && Number.isInteger(n) && n >= 1 && n <= 1440 && !out.includes(n)) out.push(n);
  }
  return out;
}

/** What the grant buttons offer when a policy sets nothing for an app. */
export const DEFAULT_QUICK_GRANTS = [15, 30, 60];

/** The quick grant minutes per app, from a policy's `appSettings`. */
export function quickGrantsOf(settings: Record<string, AppSettings> | undefined): Record<string, number[]> {
  return Object.fromEntries(Object.entries(settings ?? {}).filter(([, v]) => v.quickGrantMinutes?.length).map(([app, v]) => [app, v.quickGrantMinutes!]));
}

/** [settings] with each app's `quickGrantMinutes` set from [quick] (removed when empty). Other keys and apps are kept; undefined when nothing is left. */
export function withQuickGrants(settings: Record<string, AppSettings> | undefined, quick: Record<string, number[]>): Record<string, AppSettings> | undefined {
  const result: Record<string, AppSettings> = {};
  for (const app of new Set([...Object.keys(settings ?? {}), ...Object.keys(quick)])) {
    const { quickGrantMinutes: _old, ...rest } = settings?.[app] ?? {};
    void _old;
    const entry: AppSettings = quick[app]?.length ? { ...rest, quickGrantMinutes: quick[app] } : rest;
    if (Object.keys(entry).length) result[app] = entry;
  }
  return Object.keys(result).length ? result : undefined;
}

/** Fired on `window` after a policy is saved, so other parts of the page (the Timers card) look at the devices again soon. */
export const POLICY_SAVED = "ruthless:policy-saved";
