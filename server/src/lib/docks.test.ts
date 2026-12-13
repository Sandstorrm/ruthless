import { beforeEach, describe, expect, it } from "vitest";
import { openDb, sqliteOf, type Db } from "@/db";
import { devices, dockTablets, docks } from "@/db/schema";
import { listAlerts } from "./alerts";
import { showOnHome } from "./dock-need";
import { tabletCards } from "./dock-tablets";
import { deviceCards } from "./panel";
import { authenticateDock, createDockCode, DOCK_CODE_TTL_MS, lookUpDockCode, pairDock, pairingLocked, reportDockStatus, resetPairingMisses, revokeDock } from "./docks";
import { authenticateDevice } from "./device-auth";
import { createPairingToken } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";
import type { components } from "@/generated/schema";
import { dockStatusInput } from "./validate";

let db: Db;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  resetPairingMisses();
});

const req = (token?: string) => new Request("http://x/v1/dock/status", { headers: token ? { authorization: `Bearer ${token}` } : {} });
const info = { version: 22, platform: "linux", name: "Hall dock" };

describe("Dock pairing", () => {
  it("trades a code for a Dock that can authenticate", () => {
    const { code } = createDockCode(db);
    const paired = pairDock(db, code, info)!;
    expect(authenticateDock(db, req(paired.dockToken))).toEqual({ dockId: paired.dockId });
    expect(db.select().from(docks).get()).toMatchObject({ id: paired.dockId, name: "Hall dock", platform: "linux", version: 22 });
  });

  it("shows the code as three groups and accepts it however it is typed", () => {
    const { code } = createDockCode(db);
    expect(code).toMatch(/^[2-9A-HJKMNP-Z]{4}-[2-9A-HJKMNP-Z]{4}-[2-9A-HJKMNP-Z]{4}$/);
    expect(pairDock(db, code.toLowerCase().replaceAll("-", " "), info)).not.toBeNull();
  });

  it("works once", () => {
    const { code } = createDockCode(db);
    expect(pairDock(db, code, info)).not.toBeNull();
    expect(pairDock(db, code, info)).toBeNull();
  });

  it("expires", () => {
    const now = Date.now();
    const { code, expiresAt } = createDockCode(db, now);
    expect(expiresAt).toBe(now + DOCK_CODE_TTL_MS);
    expect(pairDock(db, code, info, now + DOCK_CODE_TTL_MS)).toBeNull();
  });

  it("does not let a Dock token work as a device token, or a device token as a Dock token", () => {
    const user = createUser(db, "Ada");
    const paired = pairDock(db, createDockCode(db).code, info)!;
    expect(authenticateDevice(db, req(paired.dockToken))).toBeNull();
    expect(authenticateDock(db, req(createPairingToken(db, user.id).pairingToken))).toBeNull();
    expect(authenticateDock(db, req())).toBeNull();
    expect(authenticateDock(db, req("nope"))).toBeNull();
  });

  it("stores only hashes", () => {
    const { code } = createDockCode(db);
    const paired = pairDock(db, code, info)!;
    const rows = JSON.stringify(sqliteOf(db).prepare("select * from tokens").all());
    expect(rows).not.toContain(paired.dockToken);
    expect(rows).not.toContain(code.replaceAll("-", ""));
  });

  it("slows a guesser down after ten wrong codes, for everyone", () => {
    const now = Date.now();
    for (let i = 0; i < 10; i++) expect(pairDock(db, "WRONGWRONG12", info, now)).toBeNull();
    expect(pairingLocked(now)).toBe(true);
    expect(pairingLocked(now + 11 * 60 * 1000)).toBe(false);
  });
});

describe("Dock revoke", () => {
  it("kills the token and hides the Dock", () => {
    const paired = pairDock(db, createDockCode(db).code, info)!;
    expect(revokeDock(db, paired.dockId)).toBe(true);
    expect(authenticateDock(db, req(paired.dockToken))).toBeNull();
    expect(revokeDock(db, paired.dockId)).toBe(false);
  });
});

describe("Dock status report", () => {
  const tablet = (serial: string, extra = {}) => ({ serial, adbSerial: serial, state: "device" as const, ...extra });

  it("replaces the tablets, keeping when each was first seen", () => {
    const { dockId } = pairDock(db, createDockCode(db).code, info)!;
    reportDockStatus(db, dockId, { version: 22, platform: "linux", tablets: [tablet("A"), tablet("B")] }, 1000);
    reportDockStatus(db, dockId, { version: 22, platform: "linux", tablets: [tablet("B", { batteryPercent: 80, charging: true })] }, 5000);
    const rows = db.select().from(dockTablets).all();
    expect(rows).toHaveLength(1);
    expect(rows[0]).toMatchObject({ serial: "B", firstSeenAt: 1000, lastSeenAt: 5000, batteryPercent: 80, charging: true });
  });

  it("keeps the Dock's own facts and ignores a tablet listed twice", () => {
    const { dockId } = pairDock(db, createDockCode(db).code, info)!;
    reportDockStatus(db, dockId, { version: 23, platform: "linux", hostname: "box", adb: { version: "34", source: "system" }, tablets: [tablet("A"), tablet("A")] });
    expect(db.select().from(docks).get()).toMatchObject({ version: 23, hostname: "box", adbVersion: "34", adbSource: "system" });
    expect(db.select().from(dockTablets).all()).toHaveLength(1);
  });
});

describe("the status the Dock sends", () => {
  it("is accepted with every field the schema lets a tablet carry", () => {
    // `Required` makes this fail to compile when the schema gains a field, so the validator cannot fall behind it again
    // (it once rejected a Dock for sending `name`, which the unit tests missed because they skip validation).
    const full: Required<components["schemas"]["DockTablet"]> = {
      serial: "S1", adbSerial: "usb-1", state: "device", name: "Anna", model: "SM-X610", androidVersion: "16", batteryPercent: 87, charging: true,
      accounts: 1, accountTypes: ["com.google"], deviceOwner: "me.sandstorm.ruthless.guard/.GuardAdminReceiver", guardInstalled: true, guardVersion: 28, busy: "Installing the Guard",
      notice: { driver: "allwinner-background", message: "Unlock the device." },
    };
    const r = dockStatusInput.safeParse({ version: 28, platform: "linux", tablets: [full] });
    expect(r.success).toBe(true);
    for (const state of ["device", "unauthorized", "offline", "no_debugging", "adb_blocked"] as const) {
      expect(dockStatusInput.safeParse({ version: 28, platform: "linux", tablets: [{ serial: "S", adbSerial: "S", state }] }).success).toBe(true);
    }
  });
});

describe("what a Dock says a person has to do", () => {
  it("is kept, shown on Home even for a paired device, alerted once, and gone with the report that leaves it out", () => {
    const user = createUser(db, "Kid");
    const dock = pairDock(db, createDockCode(db).code, info)!;
    db.insert(devices).values({ id: "d1", userId: user.id, name: "Kid's device", platform: "android", version: 87, features: "[]", pairedAt: 1, serial: "S1" }).run();
    const tablet = { serial: "S1", adbSerial: "usb-1", state: "device" as const, charging: true, deviceOwner: "me.sandstorm.ruthless.guard/.GuardAdminReceiver" };
    const notice = { driver: "allwinner-background", message: "Unlock the device." };
    const report = (t: components["schemas"]["DockTablet"]) => reportDockStatus(db, dock.dockId, { version: 88, platform: "linux", tablets: [t] });

    report({ ...tablet, notice });
    report({ ...tablet, notice });
    expect(tabletCards(db)[0]).toMatchObject({ need: "set_up", notice: notice.message });
    expect(showOnHome(tabletCards(db)[0])).toBe(true);
    expect(deviceCards(db)[0].notice).toBe(notice.message);
    expect(listAlerts(db).filter((a) => a.kind === "tablet_notice").map((a) => a.text)).toEqual(["Kid's device on Hall dock: Unlock the device."]);

    report(tablet);
    expect(tabletCards(db)[0].notice).toBeNull();
    expect(showOnHome(tabletCards(db)[0])).toBe(false);
    expect(deviceCards(db)[0].notice).toBeNull();
  });
});

describe("looking up a setup link's code", () => {
  it("finds a live code however it is typed, without using it up", () => {
    const { code, expiresAt } = createDockCode(db);
    expect(lookUpDockCode(db, code.toLowerCase().replaceAll("-", ""))).toEqual({ state: "ok", code, expiresAt });
    expect(pairDock(db, code, info)).not.toBeNull();
  });

  it("is dead once used or expired, and that is not counted as guessing", () => {
    const used = createDockCode(db, 1000).code;
    pairDock(db, used, info, 2000);
    const old = createDockCode(db, 1000).code;
    for (let i = 0; i < 20; i++) expect(lookUpDockCode(db, used, 3000)).toEqual({ state: "dead" });
    expect(lookUpDockCode(db, old, 1000 + DOCK_CODE_TTL_MS)).toEqual({ state: "dead" });
    expect(pairingLocked(3000)).toBe(false);
  });

  it("counts codes that were never issued, and then makes everyone wait", () => {
    const { code } = createDockCode(db);
    for (let i = 0; i < 10; i++) expect(lookUpDockCode(db, "AAAA-AAAA-AAAA")).toEqual({ state: "dead" });
    expect(lookUpDockCode(db, code)).toEqual({ state: "locked" });
  });
});
