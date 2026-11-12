import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { devices } from "@/db/schema";
import { eq } from "drizzle-orm";
import { authenticateDevice } from "./device-auth";
import { ingestLogs, listLogs } from "./logs";
import { deviceCards } from "./panel";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";
import { unregisterDevice } from "./unregister";
import { entryHash, GENESIS_HASH } from "./log-chain";

let db: Db;
let userId: string;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  userId = createUser(db, "Ada").id;
});

const req = (token: string) => new Request("http://x/v1/policy", { headers: { authorization: `Bearer ${token}` } });

describe("unregisterDevice", () => {
  it("hides the device and ends its token, but keeps its logs", () => {
    const p = pairDevice(db, createPairingToken(db, userId, { deviceName: "Ada tablet" }).pairingToken)!;
    const base = { seq: 1, ts: 1000, type: "removal_started", data: { version: 10 }, prevHash: GENESIS_HASH };
    ingestLogs(db, p.deviceId, [{ ...base, hash: entryHash(base) }]);
    expect(deviceCards(db, userId)).toHaveLength(1);

    unregisterDevice(db, p.deviceId, 5000);

    expect(deviceCards(db, userId)).toHaveLength(0);
    expect(authenticateDevice(db, req(p.deviceToken))).toBeNull();
    expect(db.select().from(devices).where(eq(devices.id, p.deviceId)).get()?.removedAt).toBe(5000);
    expect(listLogs(db, { userId, limit: 10 }).map((l) => l.type)).toEqual(["removal_started"]);
  });

  it("does nothing a second time", () => {
    const p = pairDevice(db, createPairingToken(db, userId).pairingToken)!;
    unregisterDevice(db, p.deviceId, 5000);
    unregisterDevice(db, p.deviceId, 9000);
    expect(db.select().from(devices).where(eq(devices.id, p.deviceId)).get()?.removedAt).toBe(5000);
  });
});
