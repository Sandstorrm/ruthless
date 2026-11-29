import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { getGrantsCount, setGrantsCount } from "./grant-settings";
import { getPlayStoreWhileDocked, setPlayStoreWhileDocked } from "./play-store-setting";
import { authenticateDevice } from "./device-auth";
import { getHeartbeatMs, HEARTBEAT_DEFAULT_MS, onlineWithinMs, recordHeartbeat, setHeartbeatMs } from "./heartbeat";
import { deviceCards } from "./panel";
import { createPairingToken, pairDevice } from "./pairing";
import { buildBundle, bumpAllBundles, createUser, ensureSharedPolicy } from "./policies";
import { setSetting } from "./settings";
import { heartbeatInput } from "./validate";

let db: Db;
let userId: string;
let deviceId: string;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  userId = createUser(db, "Ada").id;
  deviceId = pairDevice(db, createPairingToken(db, userId).pairingToken)!.deviceId;
});

describe("heartbeat interval", () => {
  it("defaults to 5 minutes and ignores a stored value out of range", () => {
    expect(getHeartbeatMs(db)).toBe(HEARTBEAT_DEFAULT_MS);
    setSetting(db, "heartbeat_interval_ms", "10");
    expect(getHeartbeatMs(db)).toBe(HEARTBEAT_DEFAULT_MS);
    setSetting(db, "heartbeat_interval_ms", "99999999");
    expect(getHeartbeatMs(db)).toBe(HEARTBEAT_DEFAULT_MS);
  });

  it("is saved and goes out in the policy bundle, with a new bundle version for everyone", () => {
    const before = buildBundle(db, userId)!;
    expect(before.heartbeatIntervalMs).toBe(HEARTBEAT_DEFAULT_MS);
    setHeartbeatMs(db, 2000);
    bumpAllBundles(db);
    const after = buildBundle(db, userId)!;
    expect(after.heartbeatIntervalMs).toBe(2000);
    expect(after.bundleVersion).toBeGreaterThan(before.bundleVersion);
  });

  it("counts a device as online for 2.5 intervals, never under 11 minutes", () => {
    expect(onlineWithinMs(1000)).toBe(11 * 60_000);
    expect(onlineWithinMs(3_600_000)).toBe(9_000_000);
  });
});

describe("heartbeat requests", () => {
  it("keeps the latest battery on the device, and -1 means unknown", () => {
    expect(recordHeartbeat(db, deviceId, { batteryPercent: 55, charging: true })).toEqual({ changed: true, chargingChanged: true });
    expect(deviceCards(db, userId)[0]).toMatchObject({ batteryPercent: 55, charging: true });
    recordHeartbeat(db, deviceId, { batteryPercent: -1, charging: false });
    expect(deviceCards(db, userId)[0].batteryPercent).toBeUndefined();
  });

  it("says what changed: nothing, only the level, or the charger", () => {
    recordHeartbeat(db, deviceId, { batteryPercent: 55, charging: true });
    expect(recordHeartbeat(db, deviceId, { batteryPercent: 55, charging: true })).toEqual({ changed: false, chargingChanged: false });
    expect(recordHeartbeat(db, deviceId, { batteryPercent: 56, charging: true })).toEqual({ changed: true, chargingChanged: false });
    expect(recordHeartbeat(db, deviceId, { batteryPercent: 56, charging: false })).toEqual({ changed: true, chargingChanged: true });
  });

  it("validates the body", () => {
    expect(heartbeatInput.safeParse({ batteryPercent: 80, charging: false }).success).toBe(true);
    expect(heartbeatInput.safeParse({ batteryPercent: 101, charging: false }).success).toBe(false);
    expect(heartbeatInput.safeParse({ batteryPercent: 5 }).success).toBe(false);
  });

  it("a device is online only while its live connection is open, whatever the heartbeat setting", () => {
    const token = pairDevice(db, createPairingToken(db, userId).pairingToken)!;
    const seen = 1_000_000;
    authenticateDevice(db, new Request("http://x/", { headers: { authorization: `Bearer ${token.deviceToken}` } }), seen);
    const online = (after: number) => deviceCards(db, userId, seen + after).find((d) => d.id === token.deviceId)!.online;
    expect(online(1_000)).toBe(false); // Seen a second ago over HTTP, but not connected.
    setHeartbeatMs(db, 3_600_000);
    expect(online(1_000)).toBe(false);
  });

  it("a Dock's quiet window is two and a half heartbeats, and at least 11 minutes", () => {
    expect(onlineWithinMs(3_000)).toBe(11 * 60_000);
    expect(onlineWithinMs(3_600_000)).toBe(9_000_000);
  });
});

describe("Play Store while docked setting", () => {
  it("is on by default, can be switched off, and goes out in the bundle with a new version", () => {
    expect(getPlayStoreWhileDocked(db)).toBe(true);
    const before = buildBundle(db, userId)!;
    expect(before.playStoreWhileDocked).toBe(true);
    setPlayStoreWhileDocked(db, false);
    bumpAllBundles(db);
    const after = buildBundle(db, userId)!;
    expect(after.playStoreWhileDocked).toBe(false);
    expect(after.bundleVersion).toBeGreaterThan(before.bundleVersion);
    setPlayStoreWhileDocked(db, true);
  });
});

describe("grants and limits setting", () => {
  it("is on by default, can be switched off, and goes out in the bundle with a new version", () => {
    expect(getGrantsCount(db)).toBe(true);
    const before = buildBundle(db, userId)!;
    expect(before.grantsCountTowardsLimits).toBe(true);
    setGrantsCount(db, false);
    bumpAllBundles(db);
    const after = buildBundle(db, userId)!;
    expect(after.grantsCountTowardsLimits).toBe(false);
    expect(after.bundleVersion).toBeGreaterThan(before.bundleVersion);
    setGrantsCount(db, true);
    expect(getGrantsCount(db)).toBe(true);
  });
});
