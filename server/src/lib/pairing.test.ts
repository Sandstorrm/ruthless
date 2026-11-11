import { beforeEach, describe, expect, it } from "vitest";
import { openDb, sqliteOf, type Db } from "@/db";
import { devices } from "@/db/schema";
import { authenticateDevice } from "./device-auth";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";

let db: Db;
let userId: string;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  userId = createUser(db, "Ada").id;
});

const req = (token?: string) => new Request("http://x/v1/policy", { headers: token ? { authorization: `Bearer ${token}` } : {} });

describe("pairing", () => {
  it("trades a pairing token for a device that can authenticate", () => {
    const { pairingToken } = createPairingToken(db, userId, { deviceName: "Ada tablet" });
    const paired = pairDevice(db, pairingToken)!;
    expect(paired.userId).toBe(userId);
    expect(authenticateDevice(db, req(paired.deviceToken))).toEqual({ deviceId: paired.deviceId, userId });
  });

  it("gives the device the name and icon chosen with the token, and a tablet icon otherwise", () => {
    const named = pairDevice(db, createPairingToken(db, userId, { deviceName: "Ada laptop", deviceIcon: "laptop" }).pairingToken)!;
    const plain = pairDevice(db, createPairingToken(db, userId).pairingToken)!;
    const rows = db.select().from(devices).all();
    expect(rows.find((d) => d.id === named.deviceId)).toMatchObject({ name: "Ada laptop", icon: "laptop" });
    expect(rows.find((d) => d.id === plain.deviceId)).toMatchObject({ name: "Device", icon: "tablet" });
  });

  it("works only once", () => {
    const { pairingToken } = createPairingToken(db, userId);
    expect(pairDevice(db, pairingToken)).not.toBeNull();
    expect(pairDevice(db, pairingToken)).toBeNull();
  });

  it("rejects unknown and expired tokens", () => {
    expect(pairDevice(db, "nope")).toBeNull();
    const now = Date.now();
    const { pairingToken } = createPairingToken(db, userId, { ttlMs: 1000, now });
    expect(pairDevice(db, pairingToken, now + 1001)).toBeNull();
  });

  it("does not accept a pairing token as a device token, or the reverse", () => {
    const { pairingToken } = createPairingToken(db, userId);
    expect(authenticateDevice(db, req(pairingToken))).toBeNull();
    const paired = pairDevice(db, createPairingToken(db, userId).pairingToken)!;
    expect(pairDevice(db, paired.deviceToken)).toBeNull();
  });

  it("rejects missing or wrong bearer tokens", () => {
    expect(authenticateDevice(db, req())).toBeNull();
    expect(authenticateDevice(db, req("nope"))).toBeNull();
  });

  it("stores only hashes", () => {
    const { pairingToken } = createPairingToken(db, userId);
    const paired = pairDevice(db, pairingToken)!;
    const rows = JSON.stringify(sqliteOf(db).prepare("select * from tokens").all());
    expect(rows).not.toContain(pairingToken);
    expect(rows).not.toContain(paired.deviceToken);
  });
});
