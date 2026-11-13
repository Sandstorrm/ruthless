import { beforeEach, describe, expect, it } from "vitest";
import { eq } from "drizzle-orm";
import { openDb, type Db } from "@/db";
import { commands, devices } from "@/db/schema";
import { queueCommand, queueDockCommand } from "./commands";
import { createDockCode, pairDock, reportDockStatus } from "./docks";
import { isOutdated, type GuardBuild } from "./guard-build";
import { queueGuardUpdates, UPDATE_MIN_DOCK_VERSION } from "./guard-update";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";
import { SERVER_URL_KEY } from "./server-url";
import { setSetting } from "./settings";

const latest: GuardBuild = { version: 35, sha256: "a".repeat(64), size: 1000 };
const T0 = Date.parse("2026-11-12T12:00:00Z");
const MIN = 60_000;

let db: Db;
let dockId: string;
let deviceId: string;
let live = new Set<string>();

const run = (now: number, build = latest) =>
  queueGuardUpdates(db, {
    latest: build, now, isLive: (id) => live.has(id),
    dispatchDevice: (id, input) => queueCommand(db, id, input, now),
    dispatchDock: (id, input) => queueDockCommand(db, id, input, now),
  });
const dock = (now: number, charging = true, version = UPDATE_MIN_DOCK_VERSION) =>
  reportDockStatus(db, dockId, { version, platform: "linux", tablets: [{ serial: "T1", adbSerial: "T1", state: "device", charging }] as never }, now);
const sent = (type: string) => db.select().from(commands).all().filter((c) => c.type === type);
const setVersion = (v: number | null) => db.update(devices).set({ version: v }).where(eq(devices.id, deviceId)).run();

beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  setSetting(db, SERVER_URL_KEY, "http://192.168.1.10:3010");
  live = new Set();
  dockId = pairDock(db, createDockCode(db).code, { version: UPDATE_MIN_DOCK_VERSION, platform: "linux" })!.dockId;
  deviceId = pairDevice(db, createPairingToken(db, createUser(db, "Anna").id, { deviceName: "Tablet", serial: "T1" }).pairingToken)!.deviceId;
  setVersion(34);
});

describe("isOutdated", () => {
  it("flags only a reported version older than the hosted one", () => {
    expect(isOutdated(34, latest)).toBe(true);
    expect(isOutdated(35, latest)).toBe(false);
    expect(isOutdated(null, latest)).toBe(false);
    expect(isOutdated(34, null)).toBe(false);
  });
});

describe("live updates", () => {
  it("pushes update_guard to an online device that is behind, with the APK's version, hash and size", () => {
    live.add(deviceId);
    expect(run(T0)).toEqual({ live: 1, adb: 0 });
    const c = sent("update_guard")[0];
    expect(c).toMatchObject({ deviceId, status: "pending" });
    expect(JSON.parse(c.params!)).toEqual({ version: 35, sha256: latest.sha256, bytes: 1000 });
    expect(c.expiresAt).toBe(T0 + 30 * MIN);
  });

  it("does nothing for an offline device with no Dock, a current device, or one that has not reported", () => {
    expect(run(T0)).toEqual({ live: 0, adb: 0 });
    live.add(deviceId);
    setVersion(35);
    expect(run(T0).live).toBe(0);
    setVersion(null);
    expect(run(T0).live).toBe(0);
  });

  it("does not send again while one waits or within the hour, and gives up after three tries", () => {
    live.add(deviceId);
    run(T0);
    expect(run(T0 + MIN).live).toBe(0); // Pending.
    db.update(commands).set({ status: "done" }).run();
    expect(run(T0 + 30 * MIN).live).toBe(0); // Done, but the hour has not passed and the device is still old.
    expect(run(T0 + 61 * MIN).live).toBe(1);
    db.update(commands).set({ status: "failed" }).run();
    expect(run(T0 + 130 * MIN).live).toBe(1);
    db.update(commands).set({ status: "failed" }).run();
    expect(run(T0 + 200 * MIN).live).toBe(0); // Three tries for v35.
    expect(run(T0 + 200 * MIN, { ...latest, version: 36 }).live).toBe(1); // A newer APK starts over.
  });

  it("leaves a device alone whose removal is pending", () => {
    live.add(deviceId);
    db.update(devices).set({ removalRequestedAt: T0 }).where(eq(devices.id, deviceId)).run();
    expect(run(T0).live).toBe(0);
  });
});

describe("the Dock's fallback", () => {
  it("updates an offline docked tablet over ADB, with the Server's address", () => {
    dock(T0);
    expect(run(T0)).toEqual({ live: 0, adb: 1 });
    const c = sent("update_guard_adb")[0];
    expect(c).toMatchObject({ dockId, status: "pending" });
    expect(JSON.parse(c.params!)).toEqual({ serial: "T1", version: 35, apkUrl: "http://192.168.1.10:3010/v1/guard.apk", apkSha256: latest.sha256 });
    expect(run(T0 + MIN).adb).toBe(0); // Pending.
  });

  it("needs the tablet charging in a Dock that is new enough and a Server address that is not loopback", () => {
    dock(T0, false);
    expect(run(T0).adb).toBe(0);
    dock(T0);
    reportDockStatus(db, dockId, { version: UPDATE_MIN_DOCK_VERSION - 1, platform: "linux", tablets: [{ serial: "T1", adbSerial: "T1", state: "device", charging: true }] as never }, T0);
    expect(run(T0).adb).toBe(0);
    dock(T0);
    setSetting(db, SERVER_URL_KEY, "http://localhost:3010");
    expect(run(T0).adb).toBe(0);
  });

  it("takes over from a live update that did not work, but only after ten minutes", () => {
    live.add(deviceId);
    dock(T0);
    run(T0); // The live push.
    db.update(commands).set({ status: "rejected" }).run(); // An older Guard does not know update_guard.
    expect(run(T0 + 5 * MIN).adb).toBe(0);
    dock(T0 + 11 * MIN);
    expect(run(T0 + 11 * MIN).adb).toBe(1);
  });
});
