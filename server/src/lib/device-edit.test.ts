import { beforeEach, describe, expect, it } from "vitest";
import { eq } from "drizzle-orm";
import { openDb, type Db } from "@/db";
import { users } from "@/db/schema";
import { authenticateDevice } from "./device-auth";
import { editDevice } from "./device-edit";
import { listLogs } from "./logs";
import { deviceCards } from "./panel";
import { createPairingToken, pairDevice } from "./pairing";
import { buildBundle, createUser, ensureSharedPolicy } from "./policies";

let db: Db;
let ada: string, bo: string;
let device: { deviceId: string; deviceToken: string };
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  ada = createUser(db, "Ada").id;
  bo = createUser(db, "Bo").id;
  device = pairDevice(db, createPairingToken(db, ada, { deviceName: "Ada tablet" }).pairingToken)!;
});

const version = (id: string) => db.select().from(users).where(eq(users.id, id)).get()!.bundleVersion;

describe("editDevice", () => {
  it("renames and changes the icon, and logs the new name", () => {
    expect(editDevice(db, device.deviceId, { name: "Kitchen", icon: "phone" })).toEqual({ ok: true, moved: false });
    expect(deviceCards(db, ada)[0]).toMatchObject({ name: "Kitchen", icon: "phone" });
    expect(listLogs(db, { userId: ada, limit: 5 })).toMatchObject([{ type: "device_renamed", data: { from: "Ada tablet", to: "Kitchen" } }]);
  });

  it("changes nothing and logs nothing when the values are the same", () => {
    expect(editDevice(db, device.deviceId, { name: "Ada tablet", icon: "tablet", userId: ada })).toEqual({ ok: true, moved: false });
    expect(listLogs(db, { userId: ada, limit: 5 })).toEqual([]);
  });

  it("moves the device to another User: its token, bundles and logs follow", () => {
    const [a, b] = [version(ada), version(bo)];
    expect(editDevice(db, device.deviceId, { userId: bo })).toEqual({ ok: true, moved: true });
    expect(deviceCards(db, ada)).toEqual([]);
    expect(deviceCards(db, bo)).toHaveLength(1);
    expect(authenticateDevice(db, new Request("http://x/v1/policy", { headers: { authorization: `Bearer ${device.deviceToken}` } }))).toMatchObject({ deviceId: device.deviceId, userId: bo });
    expect(version(ada)).toBeGreaterThan(a);
    expect(version(bo)).toBeGreaterThan(b);
    expect(buildBundle(db, bo)).toBeDefined();
    expect(listLogs(db, { userId: bo, limit: 5 })).toMatchObject([{ type: "device_moved", data: { fromUser: "Ada", toUser: "Bo" } }]);
    expect(listLogs(db, { userId: ada, limit: 5 })).toEqual([]);
  });

  it("refuses an unknown User or device, and then changes nothing at all", () => {
    expect(editDevice(db, device.deviceId, { name: "Kitchen", userId: "nope" })).toEqual({ error: "unknown_user" });
    expect(deviceCards(db, ada)[0].name).toBe("Ada tablet");
    expect(editDevice(db, "nope", { name: "x" })).toEqual({ error: "not_found" });
  });
});
