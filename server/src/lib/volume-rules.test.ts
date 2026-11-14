import { describe, expect, it } from "vitest";
import type { Rule } from "./merge";
import { describeVolume, rulesWithVolume, userRulesWithVolume, userVolumeFromRules, volumeFromRules } from "./volume-rules";

const cap = (max: number, phones?: number, id = "volume", enabled?: boolean): Rule =>
  ({ id, type: "volume_cap", ...(enabled === false && { enabled }), params: { maxPercent: max, ...(phones !== undefined && { headphoneMaxPercent: phones }) } });
const limit: Rule = { id: "limit:yt", type: "daily_limit", params: { app: "yt", minutes: 30 } };

describe("shared volume", () => {
  it("reads the cap and skips a disabled one", () => {
    expect(volumeFromRules([limit, cap(60, 40)])).toEqual({ maxPercent: 60, headphoneMaxPercent: 40 });
    expect(volumeFromRules([cap(60, undefined, "volume", false)])).toBeUndefined();
    expect(volumeFromRules([limit])).toBeUndefined();
  });

  it("writes the cap, keeps other rules, and removes it", () => {
    expect(rulesWithVolume([limit], { maxPercent: 50 })).toEqual([limit, cap(50)]);
    expect(rulesWithVolume([cap(60, 40, "v1"), limit], { maxPercent: 50 })).toEqual([cap(50, undefined, "v1"), limit]);
    expect(rulesWithVolume([limit, cap(60)], undefined)).toEqual([limit]);
  });
});

describe("User volume", () => {
  const shared = [cap(60, 40)];

  it("is Default with no rule of their own, or one that matches the shared cap", () => {
    expect(userVolumeFromRules([], shared)).toEqual({ kind: "default" });
    expect(userVolumeFromRules([cap(60, 40)], shared)).toEqual({ kind: "default" });
  });

  it("is Off when their rule switches the shared one off", () => {
    expect(userVolumeFromRules([cap(60, 40, "volume", false)], shared)).toEqual({ kind: "off" });
  });

  it("is Set with a different cap, with or without a shared one", () => {
    expect(userVolumeFromRules([cap(30)], shared)).toEqual({ kind: "set", cap: { maxPercent: 30 } });
    expect(userVolumeFromRules([cap(30)], [])).toEqual({ kind: "set", cap: { maxPercent: 30 } });
  });

  it("writes Off as a disabled copy of the shared rule, and nothing without a shared cap", () => {
    expect(userRulesWithVolume([], { kind: "off" }, shared)).toEqual([cap(60, 40, "volume", false)]);
    // With no shared cap, Off is still a disabled rule: it reads back as Off, and a cap set later does not reach this User.
    const alone = userRulesWithVolume([], { kind: "off" }, []);
    expect(alone).toMatchObject([{ id: "volume", type: "volume_cap", enabled: false }]);
    expect(userVolumeFromRules(alone, [])).toEqual({ kind: "off" });
    expect(userVolumeFromRules(alone, shared)).toEqual({ kind: "off" });
  });

  it("writes Set under the shared rule's id, and nothing when it matches", () => {
    expect(userRulesWithVolume([limit], { kind: "set", cap: { maxPercent: 30 } }, [cap(60, undefined, "v1")])).toEqual([limit, cap(30, undefined, "v1")]);
    expect(userRulesWithVolume([], { kind: "set", cap: { maxPercent: 30 } }, [])).toEqual([cap(30)]);
    expect(userRulesWithVolume([cap(30)], { kind: "set", cap: { maxPercent: 60, headphoneMaxPercent: 40 } }, shared)).toEqual([]);
    expect(userRulesWithVolume([cap(30)], { kind: "default" }, shared)).toEqual([]);
  });
});

describe("describeVolume", () => {
  it("names the caps", () => {
    expect(describeVolume(undefined)).toBe("No cap");
    expect(describeVolume({ maxPercent: 60 })).toBe("Media 60%");
    expect(describeVolume({ maxPercent: 60, headphoneMaxPercent: 40 })).toBe("Media 60%, headphones 40%");
    expect(describeVolume({ maxPercent: 40, headphoneMaxPercent: 70 })).toBe("Media 40%");
  });
});
