import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { listApps, policyApps, replaceDeviceApps } from "./apps";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, deleteUser, ensureSharedPolicy, getUserPolicy } from "./policies";

let db: Db;
let ada: string;
let adaTablet: string;
let adaPhone: string;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  ada = createUser(db, "Ada").id;
  adaTablet = pairDevice(db, createPairingToken(db, ada).pairingToken)!.deviceId;
  adaPhone = pairDevice(db, createPairingToken(db, ada).pairingToken)!.deviceId;
});

describe("app inventory", () => {
  it("replaces what a device reported before", () => {
    replaceDeviceApps(db, adaTablet, [{ id: "a", label: "A", launchable: true, system: false }, { id: "b", label: "B", launchable: true, system: false }]);
    replaceDeviceApps(db, adaTablet, [{ id: "b", label: "B", launchable: true, system: false }]);
    expect(listApps(db, ada).map((a) => a.id)).toEqual(["b"]);
  });

  it("merges a User's devices and sorts by name", () => {
    replaceDeviceApps(db, adaTablet, [{ id: "z", label: "Zoo", launchable: false, system: true }, { id: "c", label: "Chrome", launchable: true, system: false }]);
    replaceDeviceApps(db, adaPhone, [{ id: "z", label: "Zoo", launchable: true, system: true }]);
    expect(listApps(db, ada)).toEqual([
      { id: "c", label: "Chrome", launchable: true, system: false },
      { id: "z", label: "Zoo", launchable: true, system: true },
    ]);
  });

  it("keeps the latest install date across devices, and none where no device sent one", () => {
    const app = (id: string, installedAt?: number) => ({ id, label: id, launchable: true, system: false, ...(installedAt !== undefined && { installedAt }) });
    replaceDeviceApps(db, adaTablet, [app("a", 1000), app("b", 3000), app("c")]);
    replaceDeviceApps(db, adaPhone, [app("a", 2000), app("b"), app("c")]);
    expect(listApps(db, ada)).toEqual([app("a", 2000), app("b", 3000), app("c")]);
  });

  it("copes with duplicates, empty labels and big lists", () => {
    const many = Array.from({ length: 1000 }, (_, i) => ({ id: `p${i}`, label: i === 0 ? "" : `P${i}`, launchable: true, system: false }));
    replaceDeviceApps(db, adaTablet, [...many, many[1]]);
    const all = listApps(db);
    expect(all).toHaveLength(1000);
    expect(all.find((a) => a.id === "p0")!.label).toBe("p0");
  });

  it("is empty for a User with no devices", () => {
    expect(listApps(db, createUser(db, "Bo").id)).toEqual([]);
  });
});

describe("deleteUser", () => {
  it("removes the User with their devices, apps and policy", () => {
    replaceDeviceApps(db, adaTablet, [{ id: "a", label: "A", launchable: true, system: false }]);
    expect(deleteUser(db, ada)).toBe(true);
    expect(listApps(db)).toEqual([]);
    expect(getUserPolicy(db, ada)).toBeUndefined();
    expect(deleteUser(db, ada)).toBe(false);
  });
});

describe("policyApps", () => {
  it("leaves out the packages the Guard never blocks", () => {
    const app = (id: string) => ({ id, label: id, launchable: true, system: false });
    expect(policyApps([app("me.sandstorm.ruthless.guard"), app("android"), app("com.android.systemui"), app("com.example.game")]).map((a) => a.id)).toEqual(["com.example.game"]);
  });
});
