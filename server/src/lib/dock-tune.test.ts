import { beforeEach, describe, expect, it } from "vitest";
import { eq } from "drizzle-orm";
import { openDb, type Db } from "@/db";
import { devices, users } from "@/db/schema";
import { dispatchDockCommandForTest } from "./dock-test-helpers";
import { noteGuardSetup, resetTuning, TUNE_EVERY_MS, tuneSeenDevices } from "./dock-tune";
import { createDockCode, type DockTablet, pairDock, reportDockStatus } from "./docks";
import { createPairingToken, pairDevice } from "./pairing";
import { heartbeatInput } from "./validate";

let db: Db;
let dockId: string;
beforeEach(() => {
  resetTuning();
  db = openDb(":memory:");
  db.insert(users).values({ id: "u1", name: "Kid", bundleVersion: 1, createdAt: 0 }).run();
  dockId = pairDock(db, createDockCode(db).code, { version: 1, platform: "linux" })!.dockId;
});

const pair = () => pairDevice(db, createPairingToken(db, "u1").pairingToken)!.deviceId;
const sees = (serial: string, state: DockTablet["state"] = "device") => reportDockStatus(db, dockId, { version: 1, platform: "linux", tablets: [{ serial, adbSerial: serial, state }] });
const serialOf = (id: string) => db.select({ serial: devices.serial }).from(devices).where(eq(devices.id, id)).get()!.serial;
const tune = (now?: number) => tuneSeenDevices(db, dockId, dispatchDockCommandForTest(db), now);

describe("a heartbeat about the Guard's setup", () => {
  it("is accepted with and without the new fields", () => {
    expect(heartbeatInput.safeParse({ batteryPercent: 50, charging: true }).success).toBe(true);
    expect(heartbeatInput.safeParse({ batteryPercent: 50, charging: true, serial: "R5X", missing: ["usage_access", "screenshots", "battery"] }).success).toBe(true);
    expect(heartbeatInput.safeParse({ batteryPercent: 50, charging: true, missing: ["root"] }).success).toBe(false);
  });

  it("links the serial once, taking it off an earlier pairing of the same hardware", () => {
    const old = pair();
    const now = pair();
    expect(noteGuardSetup(db, old, { serial: "R5X" })).toBe(true);
    expect(noteGuardSetup(db, now, { serial: "R5X" })).toBe(true);
    expect(noteGuardSetup(db, now, { serial: "R5X" })).toBe(false);
    expect([serialOf(old), serialOf(now)]).toEqual([null, "R5X"]);
  });
});

describe("tuning a device a Dock sees", () => {
  it("asks the Dock when the Guard lacks something, then leaves it alone for a while", () => {
    noteGuardSetup(db, pair(), { serial: "R5X", missing: ["usage_access"] });
    sees("R5X");
    expect(tune(1000)).toBe(1);
    expect(tune(2000)).toBe(0);
    expect(tune(1000 + TUNE_EVERY_MS)).toBe(1);
  });

  it("asks nothing for a Guard that lacks nothing or says nothing", () => {
    noteGuardSetup(db, pair(), { serial: "R5X", missing: [] });
    noteGuardSetup(db, pair(), { serial: "R6Y" });
    sees("R5X");
    expect(tune()).toBe(0);
    sees("R6Y");
    expect(tune()).toBe(0);
  });

  it("waits until adb is allowed on the device", () => {
    noteGuardSetup(db, pair(), { serial: "R5X", missing: ["battery"] });
    sees("R5X", "unauthorized");
    expect(tune()).toBe(0);
  });
});
