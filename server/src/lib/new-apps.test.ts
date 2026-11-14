import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { replaceDeviceApps } from "./apps";
import { mergePolicy, type SharedPolicy, type UserPolicy } from "./merge";
import { applyNewApps, findNewApps, newAppLevel, reconcileNewApps } from "./new-apps";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy, getSharedPolicy, getUserPolicy, setSharedPolicy, setUserPolicy } from "./policies";

const shared = (p: Partial<SharedPolicy> = {}): SharedPolicy => ({ version: 1, ...p });
const app = (id: string, launchable = true, system = false) => ({ id, label: id, launchable, system });

describe("what a new app gets", () => {
  it("is blocked unless the policy says otherwise", () => {
    expect(newAppLevel(shared(), app("a"))).toBe("blocked");
    expect(newAppLevel(shared({ newApps: { access: "allowed" } }), app("a"))).toBe("allowed");
  });

  it("is always for a system app with no icon, whatever the setting", () => {
    expect(newAppLevel(shared({ newApps: { access: "blocked" } }), app("s", false, true))).toBe("always");
    expect(newAppLevel(shared({ newApps: { access: "blocked" } }), app("gallery", true, true))).toBe("blocked");
    expect(newAppLevel(shared({ newApps: { access: "allowed" } }), app("lib", false, false))).toBe("allowed");
  });
});

describe("finding new apps", () => {
  it("finds none while knownApps is absent", () => {
    expect(findNewApps(shared(), [app("a")])).toEqual([]);
  });

  it("an app in knownApps or in apps is not new", () => {
    const found = findNewApps(shared({ knownApps: ["k"], apps: ["l"] }), [app("k"), app("l"), app("n")]);
    expect(found.map((a) => a.id)).toEqual(["n"]);
  });
});

describe("deciding new apps", () => {
  it("the first inventory is known, except system apps with no icon, which become Always", () => {
    const r = applyNewApps(shared(), [app("a"), app("gallery", true, true), app("sys", false, true)])!;
    expect(r.added).toBe(1);
    expect(r.policy.knownApps).toEqual(["a", "gallery", "sys"]);
    expect(r.policy.apps).toEqual(["sys"]);
    expect(r.policy.alwaysOnApps).toEqual(["sys"]);
  });

  it("waits for an inventory before it learns anything", () => {
    expect(applyNewApps(shared(), [])).toBeNull();
  });

  it("whitelist: blocked adds nothing to the lists, allowed lists the app, always also puts it in alwaysOnApps", () => {
    const base = { knownApps: ["old"], apps: ["old"] };
    expect(applyNewApps(shared({ ...base, newApps: { access: "blocked" } }), [app("old"), app("n")])!.policy).toMatchObject({ apps: ["old"], knownApps: ["n", "old"] });
    expect(applyNewApps(shared({ ...base, newApps: { access: "allowed" } }), [app("old"), app("n")])!.policy).toMatchObject({ apps: ["old", "n"] });
    const always = applyNewApps(shared({ ...base, newApps: { access: "always" } }), [app("n")])!.policy;
    expect(always).toMatchObject({ apps: ["old", "n"], alwaysOnApps: ["n"] });
  });

  it("blacklist: blocked lists the app, allowed leaves it out", () => {
    const base = { mode: "blacklist" as const, knownApps: [] as string[], apps: ["x"] };
    expect(applyNewApps(shared({ ...base, newApps: { access: "blocked" } }), [app("n")])!.policy.apps).toEqual(["x", "n"]);
    expect(applyNewApps(shared({ ...base, newApps: { access: "allowed" } }), [app("n")])!.policy.apps).toEqual(["x"]);
  });

  it("the timer template gives every new app its own rules, whatever its access", () => {
    const timer = { limitMinutes: 30, windows: [{ mode: "allow" as const, days: [5, 1], from: "15:00", to: "18:00" }] };
    const blocked = applyNewApps(shared({ knownApps: [], newApps: { access: "blocked", timer } }), [app("n")])!.policy;
    expect(blocked.apps).toEqual([]);
    expect(blocked.rules).toHaveLength(2);
    const s = shared({ knownApps: [], newApps: { access: "allowed", timer } });
    const p = applyNewApps(s, [app("n"), app("sys", false, true)])!.policy;
    expect(p.apps).toEqual(["n", "sys"]); // sys: always, and no rules of its own
    expect(p.rules).toEqual([
      { id: "limit:n", type: "daily_limit", params: { app: "n", minutes: 30 } },
      { id: "window:n:new0", type: "schedule", params: { app: "n", mode: "allow", days: [1, 5], from: "15:00", to: "18:00" } },
    ]);
  });

  it("a listed app that was never known is only learned", () => {
    const r = applyNewApps(shared({ knownApps: [], apps: ["a"] }), [app("a")])!;
    expect(r.added).toBe(0);
    expect(r.policy).toMatchObject({ knownApps: ["a"], apps: ["a"] });
  });

  it("changes nothing once everything is known", () => {
    expect(applyNewApps(shared({ knownApps: ["a"] }), [app("a")])).toBeNull();
  });

  it("the decided app is an ordinary app: blocking it again sticks", () => {
    const p = applyNewApps(shared({ knownApps: [], newApps: { access: "allowed" } }), [app("n")])!.policy;
    const blocked = { ...p, apps: [] };
    expect(applyNewApps(blocked, [app("n")])).toBeNull();
    expect(mergePolicy(blocked, { version: 1 }).apps).toEqual([]);
  });
});

describe("on the server", () => {
  let db: Db;
  let device: string;
  beforeEach(() => {
    db = openDb(":memory:");
    ensureSharedPolicy(db);
    const ada = createUser(db, "Ada").id;
    device = pairDevice(db, createPairingToken(db, ada).pairingToken)!.deviceId;
  });

  it("does nothing until a device reports apps, then learns them and sends the change to the devices", () => {
    expect(reconcileNewApps(db)).toBe(0);
    replaceDeviceApps(db, device, [app("a"), app("sys", false, true)]);
    expect(reconcileNewApps(db)).toBe(1);
    expect(getSharedPolicy(db)).toMatchObject({ knownApps: ["a", "sys"], apps: ["sys"], alwaysOnApps: ["sys"] });
    replaceDeviceApps(db, device, [app("a"), app("sys", false, true), app("b")]);
    expect(reconcileNewApps(db)).toBe(1);
    expect(getSharedPolicy(db).apps).toEqual(["sys"]); // b is blocked by default
    expect(getSharedPolicy(db).knownApps).toContain("b");
    expect(reconcileNewApps(db)).toBe(0);
  });

  it("a saved policy from an old page does not make the server forget what it learned", () => {
    replaceDeviceApps(db, device, [app("a")]);
    reconcileNewApps(db);
    const { version: _v, ...old } = getSharedPolicy(db);
    void _v;
    replaceDeviceApps(db, device, [app("a"), app("b")]);
    reconcileNewApps(db);
    setSharedPolicy(db, old);
    expect(getSharedPolicy(db).knownApps).toEqual(["a", "b"]);
  });
});

describe("Users who differ from the shared setting", () => {
  let db: Db;
  let device: string;
  let ada: string;
  beforeEach(() => {
    db = openDb(":memory:");
    ensureSharedPolicy(db);
    ada = createUser(db, "Ada").id;
    device = pairDevice(db, createPairingToken(db, ada).pairingToken)!.deviceId;
    replaceDeviceApps(db, device, [app("a")]);
    reconcileNewApps(db); // The first inventory: "a" is known.
  });
  /** A new app "n" turns up with this shared setting and this User policy. */
  const appear = (sharedDoc: Partial<SharedPolicy>, userDoc: Partial<UserPolicy>, extra = [app("n")]) => {
    const { version: _v, ...s } = getSharedPolicy(db);
    void _v;
    setSharedPolicy(db, { ...s, ...sharedDoc });
    setUserPolicy(db, ada, userDoc);
    replaceDeviceApps(db, device, [app("a"), ...extra]);
    reconcileNewApps(db);
    return { shared: getSharedPolicy(db), user: getUserPolicy(db, ada)! };
  };

  it("a User who allows what the shared policy blocks gets the app in their whitelist only", () => {
    const { shared, user } = appear({ newApps: { access: "blocked" } }, { newApps: { access: "allowed" } });
    expect(shared.apps).toEqual([]);
    expect(user.whitelist).toEqual(["n"]);
    const e = mergePolicy(shared, user);
    expect(e.whitelist).toContain("n");
  });

  it("a User who blocks what the shared policy allows gets the app in their blacklist", () => {
    const { shared, user } = appear({ newApps: { access: "allowed" } }, { newApps: { access: "blocked" } });
    expect(shared.apps).toEqual(["n"]);
    expect(user.blacklist).toEqual(["n"]);
  });

  it("a User who makes it Always gets it in their own whitelist and always-on list", () => {
    const { user } = appear({ newApps: { access: "blocked" } }, { newApps: { access: "always" } });
    expect(user.whitelist).toEqual(["n"]);
    expect(user.alwaysOnApps).toEqual(["n"]);
  });

  it("a User who matches the shared setting, or has no override, is left alone", () => {
    const same = appear({ newApps: { access: "allowed" } }, { newApps: { access: "allowed" } });
    expect(same.user).toMatchObject({ newApps: { access: "allowed" } });
    expect(same.user.whitelist).toBeUndefined();
    expect(same.user.blacklist).toBeUndefined();
  });

  it("a User's own timer replaces the shared template: a changed limit, no limit, other windows", () => {
    const shared = { newApps: { access: "allowed" as const, timer: { limitMinutes: 30, windows: [{ mode: "allow" as const, days: [1], from: "15:00", to: "18:00" }] } } };
    const custom = appear(shared, { newApps: { timer: { limitMinutes: 10, windows: [{ mode: "block", days: [6], from: "08:00", to: "09:00" }] } } });
    const eff = mergePolicy(custom.shared, custom.user).rules.filter((r) => (r.params as { app: string }).app === "n");
    expect(eff.map((r) => [r.id, r.params])).toEqual([
      ["limit:n", { app: "n", minutes: 10 }],
      ["window:n:newu0", { app: "n", mode: "block", days: [6], from: "08:00", to: "09:00" }],
    ]);
  });

  it("a User with no limit of their own switches the shared limit off", () => {
    const { shared, user } = appear({ newApps: { access: "allowed", timer: { limitMinutes: 30 } } }, { newApps: { timer: {} } });
    expect(shared.rules).toHaveLength(1);
    expect(mergePolicy(shared, user).rules).toEqual([]);
  });

  it("a User with their own always-on list gets new system apps added to it", () => {
    replaceDeviceApps(db, device, [app("a")]);
    const { version: _v, ...s } = getSharedPolicy(db);
    void _v;
    setUserPolicy(db, ada, { alwaysOnApps: ["x"] });
    replaceDeviceApps(db, device, [app("a"), app("sys", false, true)]);
    reconcileNewApps(db);
    expect(getUserPolicy(db, ada)!.alwaysOnApps).toEqual(["sys", "x"]);
    void s;
  });
});

describe("validation", () => {
  it("accepts a User's own newApps, including an empty timer", async () => {
    const { userPolicyInput } = await import("./validate");
    expect(userPolicyInput.safeParse({ newApps: { access: "always", timer: {} } }).success).toBe(true);
    expect(userPolicyInput.safeParse({ newApps: { access: "timer" } }).success).toBe(false);
  });
});
