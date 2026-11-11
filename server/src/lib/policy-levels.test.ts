import { describe, expect, it } from "vitest";
import { sharedLevelOf, userDocFrom, userLevelsFrom, withSharedLevel, type UserLevel } from "./policy-levels";

describe("shared levels", () => {
  it("reads Blocked, Allowed and Always in both modes", () => {
    expect(sharedLevelOf("whitelist", ["a"], [], "a")).toBe("allowed");
    expect(sharedLevelOf("whitelist", ["a"], ["a"], "a")).toBe("always");
    expect(sharedLevelOf("whitelist", [], ["a"], "a")).toBe("blocked");
    expect(sharedLevelOf("blacklist", ["a"], [], "a")).toBe("blocked");
    expect(sharedLevelOf("blacklist", [], [], "a")).toBe("allowed");
  });

  it("writes each level into the right lists for the mode", () => {
    expect(withSharedLevel("whitelist", [], [], ["a"], "always")).toEqual({ apps: ["a"], alwaysOnApps: ["a"] });
    expect(withSharedLevel("whitelist", ["a"], ["a"], ["a"], "blocked")).toEqual({ apps: [], alwaysOnApps: [] });
    expect(withSharedLevel("blacklist", ["a"], [], ["a"], "allowed")).toEqual({ apps: [], alwaysOnApps: [] });
    expect(withSharedLevel("blacklist", [], [], ["a", "b"], "blocked")).toEqual({ apps: ["a", "b"], alwaysOnApps: [] });
  });
});

describe("user levels", () => {
  const sharedAlways = ["s"];
  const cases: Record<string, UserLevel>[] = [
    {},
    { a: "allow" },
    { a: "block" },
    { a: "always" },
    { s: "allow" },
    { s: "always" },
    { s: "block" },
    { a: "always", b: "block", s: "allow", c: "allow" },
  ];

  it("round-trips every combination through the stored lists", () => {
    for (const levels of cases) {
      const doc = userDocFrom(levels, sharedAlways);
      expect(userLevelsFrom(doc, sharedAlways)).toEqual(levels);
    }
  });

  it("keeps following the shared always-on list unless a choice makes it differ", () => {
    expect(userDocFrom({ a: "allow" }, sharedAlways).alwaysOnApps).toBeUndefined();
    expect(userDocFrom({ s: "always" }, sharedAlways).alwaysOnApps).toBeUndefined();
    expect(userDocFrom({ a: "always" }, sharedAlways).alwaysOnApps).toEqual(["a", "s"]);
    expect(userDocFrom({ s: "allow" }, sharedAlways).alwaysOnApps).toEqual([]);
  });

  it("allows an Always app even when the shared policy blocks it", () => {
    expect(userDocFrom({ a: "always" }, []).whitelist).toEqual(["a"]);
  });
});
