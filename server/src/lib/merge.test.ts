import { describe, expect, it } from "vitest";
import { appAccess, isManageable, mergePolicy, RESTRICTION_DEFAULTS, type SharedPolicy, type UserPolicy } from "./merge";

const shared = (p: Partial<SharedPolicy> = {}): SharedPolicy => ({ version: 1, ...p });
const user = (p: Partial<UserPolicy> = {}): UserPolicy => ({ version: 1, ...p });

describe("mergePolicy", () => {
  it("applies defaults when nothing is set", () => {
    const e = mergePolicy(shared(), user());
    expect(e).toMatchObject({
      mode: "whitelist", apps: [], blockedBehaviour: "hidden", showSystemApps: false, alwaysOnApps: [],
      dailyResetTime: "04:00", rules: [], newApps: { access: "blocked" },
    });
    expect(e.knownApps).toBeUndefined();
    expect(e.restrictions).toEqual(RESTRICTION_DEFAULTS);
  });

  it("merges newApps by field, and a User's timer replaces the shared one as a whole", () => {
    const e = mergePolicy(shared({ newApps: { access: "allowed", timer: { limitMinutes: 30 } } }), user({ newApps: { timer: {} } }));
    expect(e.newApps).toEqual({ access: "allowed", timer: {} });
    expect(mergePolicy(shared({ newApps: { access: "allowed" } }), user({ newApps: { access: "always" } })).newApps.access).toBe("always");
  });

  it("lets User scalars win, including false", () => {
    const e = mergePolicy(shared({ showSystemApps: true, dailyResetTime: "05:00" }), user({ showSystemApps: false }));
    expect(e.showSystemApps).toBe(false);
    expect(e.dailyResetTime).toBe("05:00");
  });

  it("replaces alwaysOnApps wholesale, even with an empty list", () => {
    expect(mergePolicy(shared({ alwaysOnApps: ["a"] }), user({ alwaysOnApps: [] })).alwaysOnApps).toEqual([]);
    expect(mergePolicy(shared({ alwaysOnApps: ["a"] }), user()).alwaysOnApps).toEqual(["a"]);
  });

  it("merges appSettings per app and restrictions key by key", () => {
    const e = mergePolicy(
      shared({ appSettings: { a: { quickGrantMinutes: [15] }, b: { quickGrantMinutes: [5] } }, restrictions: { blockSafeMode: false } }),
      user({ appSettings: { a: { quickGrantMinutes: [30] } }, restrictions: { blockVpnChanges: false } }),
    );
    expect(e.appSettings).toEqual({ a: { quickGrantMinutes: [30] }, b: { quickGrantMinutes: [5] } });
    expect(e.restrictions).toMatchObject({ blockSafeMode: false, blockVpnChanges: false, blockFactoryReset: true });
  });

  it("blocks installs by default and lets a User override it", () => {
    expect(mergePolicy(shared(), user()).restrictions.blockInstalls).toBe(true);
    expect(mergePolicy(shared({ restrictions: { blockInstalls: false } }), user()).restrictions.blockInstalls).toBe(false);
    expect(mergePolicy(shared({ restrictions: { blockInstalls: false } }), user({ restrictions: { blockInstalls: true } })).restrictions.blockInstalls).toBe(true);
    // Block user switching is on by default, and a User value wins over the shared one.
    expect(mergePolicy(shared(), user()).restrictions.blockUserSwitching).toBe(true);
    expect(mergePolicy(shared({ restrictions: { blockUserSwitching: false } }), user()).restrictions.blockUserSwitching).toBe(false);
    expect(mergePolicy(shared({ restrictions: { blockUserSwitching: false } }), user({ restrictions: { blockUserSwitching: true } })).restrictions.blockUserSwitching).toBe(true);
  });

  it("merges rules by id, drops disabled ones, keeps shared order then User-only rules", () => {
    const r = (id: string, extra = {}) => ({ id, type: "daily_limit", params: {}, ...extra });
    const e = mergePolicy(
      shared({ rules: [r("a"), r("b"), r("c")] }),
      user({ rules: [r("b", { params: { minutes: 1 } }), r("c", { enabled: false }), r("d")] }),
    );
    expect(e.rules.map((x) => x.id)).toEqual(["a", "b", "d"]);
    expect(e.rules[1].params).toEqual({ minutes: 1 });
  });

  it("ignores mode, apps and blockedBehaviour from the User side by construction", () => {
    const e = mergePolicy(shared({ mode: "blacklist", apps: ["x"], blockedBehaviour: "greyed" }), user());
    expect([e.mode, e.apps, e.blockedBehaviour]).toEqual(["blacklist", ["x"], "greyed"]);
  });
});

describe("appAccess (the MERGE.md example)", () => {
  const e = mergePolicy(
    shared({ mode: "blacklist", apps: ["chrome", "youtube"] }),
    user({ whitelist: ["youtube"], blacklist: ["tiktok"] }),
  );
  it("youtube allowed, tiktok blocked, chrome blocked, others allowed", () => {
    expect(appAccess(e, "youtube")).toBe("allowed");
    expect(appAccess(e, "tiktok")).toBe("blocked");
    expect(appAccess(e, "chrome")).toBe("blocked");
    expect(appAccess(e, "calculator")).toBe("allowed");
  });

  it("blacklist wins over whitelist for the same app", () => {
    const x = mergePolicy(shared(), user({ whitelist: ["a"], blacklist: ["a"] }));
    expect(appAccess(x, "a")).toBe("blocked");
  });

  it("whitelist mode allows only listed apps", () => {
    const x = mergePolicy(shared({ mode: "whitelist", apps: ["a"] }), user());
    expect(appAccess(x, "a")).toBe("allowed");
    expect(appAccess(x, "b")).toBe("blocked");
  });

  it("always-on apps do not bypass blocking", () => {
    const x = mergePolicy(shared({ alwaysOnApps: ["a"] }), user());
    expect(appAccess(x, "a")).toBe("blocked");
  });
});

describe("isManageable", () => {
  const off = mergePolicy(shared(), user());
  const on = mergePolicy(shared({ showSystemApps: true }), user());
  it("manages launcher apps always, other system apps only when shown", () => {
    expect(isManageable(off, { hasLauncherIcon: true, isSystem: true })).toBe(true);
    expect(isManageable(off, { hasLauncherIcon: false, isSystem: true })).toBe(false);
    expect(isManageable(on, { hasLauncherIcon: false, isSystem: true })).toBe(true);
  });
});
