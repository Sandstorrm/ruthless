import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { authenticateDevice } from "./device-auth";
import { listLogs } from "./logs";
import { deviceCards } from "./panel";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";
import { forgetExpiredRemovals, REMOVAL_GRACE_MS, removalPending, requestRemoval } from "./remove-device";
import { unregisterDevice } from "./unregister";

let db: Db;
let userId: string;
let device: { deviceId: string; deviceToken: string };
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  userId = createUser(db, "Ada").id;
  device = pairDevice(db, createPairingToken(db, userId, { deviceName: "Ada tablet" }).pairingToken)!;
});

const req = () => new Request("http://x/v1/policy", { headers: { authorization: `Bearer ${device.deviceToken}` } });
const logTypes = () => listLogs(db, { userId, limit: 20 }).map((l) => l.type);

describe("requestRemoval", () => {
  it("marks the device pending and logs it once", () => {
    expect(removalPending(db, device.deviceId)).toBe(false);
    expect(requestRemoval(db, device.deviceId, false, 1000)).toBe(true);
    expect(requestRemoval(db, device.deviceId, false, 2000)).toBe(false);
    expect(removalPending(db, device.deviceId)).toBe(true);
    expect(listLogs(db, { userId, limit: 20 })).toMatchObject([{ type: "removal_requested", seq: -1, data: { online: false } }]);
  });

  it("stops being pending once the Guard has unregistered", () => {
    requestRemoval(db, device.deviceId, true, 1000);
    unregisterDevice(db, device.deviceId, 2000);
    expect(removalPending(db, device.deviceId)).toBe(false);
  });

  it("ignores a device that does not exist", () => {
    expect(requestRemoval(db, "nope", true)).toBe(false);
  });
});

describe("forgetExpiredRemovals", () => {
  it("waits the full 24 hours", () => {
    requestRemoval(db, device.deviceId, false, 1000);
    expect(forgetExpiredRemovals(db, 1000 + REMOVAL_GRACE_MS - 1)).toEqual([]);
    expect(deviceCards(db, userId, 1000 + REMOVAL_GRACE_MS - 1)).toHaveLength(1);
  });

  it("then hides the device, ends its token and keeps the logs", () => {
    requestRemoval(db, device.deviceId, false, 1000);
    expect(forgetExpiredRemovals(db, 1000 + REMOVAL_GRACE_MS)).toEqual([device.deviceId]);
    expect(deviceCards(db, userId, 1000 + REMOVAL_GRACE_MS)).toHaveLength(0);
    expect(authenticateDevice(db, req())).toBeNull();
    expect(logTypes()).toEqual(["device_forgotten", "removal_requested"]);
  });

  it("leaves a device alone that removed itself in time", () => {
    requestRemoval(db, device.deviceId, true, 1000);
    unregisterDevice(db, device.deviceId, 2000);
    expect(forgetExpiredRemovals(db, 1000 + REMOVAL_GRACE_MS)).toEqual([]);
    expect(logTypes()).toEqual(["removal_requested"]);
  });
});
