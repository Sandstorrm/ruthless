import { describe, expect, it } from "vitest";
import type { Rule } from "./merge";
import { describeDocking, dockingFromRules, FIRST_DOCKING, rulesWithDocking, userDockingFromRules, userRulesWithDocking, type DockingConfig } from "./docking-rules";

const cfg: DockingConfig = { deadline: "21:00", durationMinutes: 45, penalty: { type: "subtract_time", minutes: 20 } };
const other: Rule = { id: "limit:yt", type: "daily_limit", params: { app: "yt", minutes: 30 } };

describe("shared docking rule", () => {
  it("writes the rule in the schema's shape and reads it back", () => {
    const rules = rulesWithDocking([other], cfg);
    expect(rules).toEqual([other, { id: "docking", type: "docking", params: { deadline: "21:00", durationMinutes: 45, penalty: { type: "subtract_time", params: { minutes: 20 } } } }]);
    expect(dockingFromRules(rules)).toEqual(cfg);
  });
  it("leaves out a zero stay, and writes a restricted day without params", () => {
    const rule = rulesWithDocking([], { deadline: "20:30", durationMinutes: 0, penalty: { type: "restricted_day" } })[0];
    expect(rule.params).toEqual({ deadline: "20:30", penalty: { type: "restricted_day" } });
    expect(dockingFromRules([rule])).toEqual({ deadline: "20:30", durationMinutes: 0, penalty: { type: "restricted_day" } });
  });
  it("writes and reads a rule with no penalty, and describes it", () => {
    const rule = rulesWithDocking([], { deadline: "20:30", durationMinutes: 0, penalty: { type: "none" } })[0];
    expect(rule.params).toEqual({ deadline: "20:30", penalty: { type: "none" } });
    expect(dockingFromRules([rule])).toEqual({ deadline: "20:30", durationMinutes: 0, penalty: { type: "none" } });
    expect(describeDocking({ deadline: "20:30", durationMinutes: 0, penalty: { type: "none" } })).toBe("Docked at 20:30; no penalty");
  });
  it("removes the rule and keeps the others, or keeps its place when changed", () => {
    expect(rulesWithDocking(rulesWithDocking([other], cfg), undefined)).toEqual([other]);
    const placed = rulesWithDocking([{ id: "docking", type: "docking", params: {} }, other], FIRST_DOCKING);
    expect(placed.map((r) => r.id)).toEqual(["docking", "limit:yt"]);
  });
});

describe("User docking choice", () => {
  const shared = rulesWithDocking([], cfg);
  it("follows the shared rule unless told otherwise", () => {
    expect(userDockingFromRules([], shared)).toEqual({ kind: "default" });
    expect(userRulesWithDocking([], { kind: "default" }, shared)).toEqual([]);
  });
  it("switches the shared rule off by id", () => {
    const user = userRulesWithDocking([], { kind: "off" }, shared);
    expect(user).toMatchObject([{ id: "docking", enabled: false }]);
    expect(userDockingFromRules(user, shared)).toEqual({ kind: "off" });
  });
  it("replaces it with an own rule under the same id, and a copy of the shared one writes nothing", () => {
    const mine: DockingConfig = { ...cfg, deadline: "20:00" };
    const user = userRulesWithDocking([other], { kind: "set", config: mine }, shared);
    expect(user.find((r) => r.type === "docking")?.id).toBe("docking");
    expect(userDockingFromRules(user, shared)).toEqual({ kind: "set", config: mine });
    expect(userRulesWithDocking([], { kind: "set", config: cfg }, shared)).toEqual([]);
  });
  it("switches off even when there is no shared rule: a disabled rule keeps the place, and reads back as Off", () => {
    const user = userRulesWithDocking([], { kind: "off" }, []);
    expect(user).toMatchObject([{ id: "docking", type: "docking", enabled: false }]);
    expect(userDockingFromRules(user, [])).toEqual({ kind: "off" });
    // A shared rule switched on afterwards does not reach this User.
    expect(userDockingFromRules(user, shared)).toEqual({ kind: "off" });
    expect(dockingFromRules(user)).toBeUndefined();
  });
});

describe("describeDocking", () => {
  it("says it in words", () => {
    expect(describeDocking(undefined)).toBe("No docking rule");
    expect(describeDocking(cfg)).toBe("Docked at 21:00 and for 45 min after; 20 min off the limits next day");
    expect(describeDocking({ deadline: "20:00", durationMinutes: 0, penalty: { type: "restricted_day" } })).toBe("Docked at 20:00; a restricted day next day");
  });
});
