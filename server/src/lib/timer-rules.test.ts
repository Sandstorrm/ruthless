import { describe, expect, it } from "vitest";
import type { Rule } from "./merge";
import { describeDays, describeTimers, parseMinutes, quickGrantsOf, rulesFromTimers, timersFromRules, userRulesFromTimers, userTimersFromRules, withQuickGrants, type AppTimers } from "./timer-rules";

const limit = (app: string, minutes: number, id = `limit:${app}`, enabled?: boolean): Rule => ({ id, type: "daily_limit", ...(enabled === false && { enabled }), params: { app, minutes } });
const sched = (id: string, app: string, mode: "allow" | "block", days: number[], from: string, to: string, enabled?: boolean): Rule =>
  ({ id, type: "schedule", ...(enabled === false && { enabled }), params: { app, mode, days, from, to } });
const other: Rule = { id: "vol", type: "volume_cap", params: { maxPercent: 50 } };

describe("shared timers", () => {
  it("reads limits and windows per app and skips disabled and unknown rules", () => {
    const t = timersFromRules([limit("yt", 30), sched("w1", "yt", "allow", [1, 2], "15:00", "18:00"), limit("tt", 10, "x", false), other]);
    expect(Object.keys(t)).toEqual(["yt"]);
    expect(t.yt).toEqual({ limit: 30, windows: [{ id: "w1", mode: "allow", days: [1, 2], from: "15:00", to: "18:00" }] });
  });

  it("writes them back and keeps other rules", () => {
    const rules = [other, limit("yt", 30)];
    const t: Record<string, AppTimers> = { yt: { limit: 45, windows: [{ id: "w1", mode: "block", days: [6, 5], from: "09:00", to: "12:00" }] }, tt: { windows: [] } };
    expect(rulesFromTimers(t, rules)).toEqual([other, limit("yt", 45), sched("w1", "yt", "block", [5, 6], "09:00", "12:00")]);
  });

  it("round trips and drops an app with no limit and no windows", () => {
    const rules = [limit("yt", 30), sched("w1", "yt", "allow", [1], "15:00", "18:00"), limit("tt", 20)];
    expect(rulesFromTimers(timersFromRules(rules), rules)).toEqual([limit("tt", 20), limit("yt", 30), sched("w1", "yt", "allow", [1], "15:00", "18:00")].sort((a, b) => rules.findIndex((r) => r.id === a.id) - rules.findIndex((r) => r.id === b.id)));
    expect(rulesFromTimers({ yt: { windows: [] } }, rules)).toEqual([]);
  });
});

describe("User timers", () => {
  const shared = [limit("yt", 30, "s-limit"), sched("w1", "yt", "allow", [1, 2, 3, 4, 5], "15:00", "18:00")];

  it("follows the shared policy by default", () => {
    expect(userTimersFromRules([], shared)).toEqual({});
    expect(userRulesFromTimers({ yt: { limit: { kind: "default" }, off: [], own: [] } }, [], shared)).toEqual([]);
  });

  it("sets their own limit under the shared rule's id, so it replaces and does not add", () => {
    const rules = userRulesFromTimers({ yt: { limit: { kind: "set", minutes: 60 }, off: [], own: [] } }, [], shared);
    expect(rules).toEqual([limit("yt", 60, "s-limit")]);
    expect(userTimersFromRules(rules, shared).yt.limit).toEqual({ kind: "set", minutes: 60 });
  });

  it("writes nothing for a value equal to the shared one", () => {
    expect(userRulesFromTimers({ yt: { limit: { kind: "set", minutes: 30 }, off: [], own: [] } }, [], shared)).toEqual([]);
  });

  it("switches the shared limit off for the User", () => {
    const rules = userRulesFromTimers({ yt: { limit: { kind: "none" }, off: [], own: [] } }, [], shared);
    expect(rules).toEqual([limit("yt", 30, "s-limit", false)]);
    expect(userTimersFromRules(rules, shared).yt.limit).toEqual({ kind: "none" });
  });

  it("uses an own id for a limit when the shared policy has none, and ignores None", () => {
    const t = { tt: { limit: { kind: "set", minutes: 10 } as const, off: [], own: [] } };
    expect(userRulesFromTimers(t, [], shared)).toEqual([limit("tt", 10)]);
    expect(userRulesFromTimers({ tt: { ...t.tt, limit: { kind: "none" } } }, [], shared)).toEqual([]);
  });

  it("switches a shared window off and adds their own", () => {
    const own = { id: "mine", mode: "block" as const, days: [7], from: "10:00", to: "11:00" };
    const rules = userRulesFromTimers({ yt: { limit: { kind: "default" }, off: ["w1"], own: [own] } }, [other], shared);
    expect(rules).toEqual([other, sched("w1", "yt", "allow", [1, 2, 3, 4, 5], "15:00", "18:00", false), sched("mine", "yt", "block", [7], "10:00", "11:00")]);
    const back = userTimersFromRules(rules, shared);
    expect(back.yt.off).toEqual(["w1"]);
    expect(back.yt.own).toEqual([own]);
  });
});

describe("wording", () => {
  it("describes days", () => {
    expect(describeDays([1, 2, 3, 4, 5])).toBe("Mon–Fri");
    expect(describeDays([6, 7])).toBe("Sat, Sun");
    expect(describeDays([1, 2, 3, 4, 5, 6, 7])).toBe("Every day");
    expect(describeDays([1, 3])).toBe("Mon, Wed");
  });

  it("summarises an app's timers", () => {
    expect(describeTimers(undefined)).toBe("No limits");
    expect(describeTimers({ limit: 30, windows: [{ id: "w", mode: "allow", days: [1, 2, 3, 4, 5], from: "15:00", to: "18:00" }] })).toBe("30 min/day · Only Mon–Fri 15:00–18:00");
    expect(describeTimers({ limit: 0, windows: [] })).toBe("Blocked all day");
  });

  it("parses minutes", () => {
    expect(parseMinutes("15, 30 60,15, 0, x, 2000, 1.5")).toEqual([15, 30, 60]);
    expect(parseMinutes("")).toEqual([]);
  });
});

describe("quick grants", () => {
  it("reads them per app and skips empty lists", () => {
    expect(quickGrantsOf({ yt: { quickGrantMinutes: [15, 30] }, tt: { quickGrantMinutes: [] }, maps: {} })).toEqual({ yt: [15, 30] });
    expect(quickGrantsOf(undefined)).toEqual({});
  });

  it("writes them and removes an app that ends up empty", () => {
    expect(withQuickGrants({ yt: { quickGrantMinutes: [5] }, tt: { quickGrantMinutes: [5] } }, { yt: [15], tt: [] })).toEqual({ yt: { quickGrantMinutes: [15] } });
    expect(withQuickGrants(undefined, {})).toBeUndefined();
    expect(withQuickGrants(undefined, { yt: [10] })).toEqual({ yt: { quickGrantMinutes: [10] } });
  });
});
