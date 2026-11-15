import { beforeEach, describe, expect, it } from "vitest";
import { openDb, sqliteOf, type Db } from "@/db";
import { entryHash, GENESIS_HASH, type LogEntry } from "./log-chain";
import { logFilters } from "./log-filters";
import { dismissFlags, ingestLogs } from "./logs";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";

let db: Db;
let ada: { userId: string; deviceId: string };
let bo: { userId: string; deviceId: string };

function chain(count: number, from = 1): LogEntry[] {
  const out: LogEntry[] = [];
  let prevHash = GENESIS_HASH;
  for (let i = 0; i < count; i++) {
    const e = { seq: from + i, ts: 1_700_000_000_000 + i * 1000, bootElapsedMs: 1000, type: "boot", data: { bootCount: i }, prevHash, hash: "" };
    e.hash = entryHash(e);
    out.push(e);
    prevHash = e.hash;
  }
  return out;
}

const pair = (name: string) => {
  const userId = createUser(db, name).id;
  return { userId, deviceId: pairDevice(db, createPairingToken(db, userId).pairingToken)!.deviceId };
};

beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  ada = pair("Ada");
  bo = pair("Bo");
});

describe("logFilters", () => {
  it("lists every User by name and the devices of the chosen User", () => {
    expect(logFilters(db, {}).users.map((u) => u.name)).toEqual(["Ada", "Bo"]);
    expect(logFilters(db, {}).devices.map((d) => d.id).sort()).toEqual([ada.deviceId, bo.deviceId].sort());
    expect(logFilters(db, { userId: bo.userId }).devices.map((d) => d.id)).toEqual([bo.deviceId]);
  });

  it("keeps a device of the chosen User and drops one of another User", () => {
    expect(logFilters(db, { userId: ada.userId, deviceId: ada.deviceId }).deviceId).toBe(ada.deviceId);
    expect(logFilters(db, { userId: ada.userId, deviceId: bo.deviceId }).deviceId).toBeUndefined();
    expect(logFilters(db, { deviceId: bo.deviceId }).deviceId).toBe(bo.deviceId);
  });

  it("hides removed devices from the menu", () => {
    sqliteOf(db).prepare("UPDATE devices SET removed_at = 1 WHERE id = ?").run(bo.deviceId);
    expect(logFilters(db, {}).devices.map((d) => d.id)).toEqual([ada.deviceId]);
  });

  it("groups the open log chain problems of the scope, and stops listing them once dismissed", () => {
    ingestLogs(db, ada.deviceId, chain(2, 5)); // Entries 1 to 4 are missing.
    ingestLogs(db, bo.deviceId, chain(2, 9));
    expect(logFilters(db, {}).flagGroups).toHaveLength(2);
    expect(logFilters(db, { userId: ada.userId }).flagGroups.map((g) => g.deviceId)).toEqual([ada.deviceId]);
    expect(logFilters(db, { userId: ada.userId, deviceId: bo.deviceId }).flagGroups.map((g) => g.deviceId)).toEqual([ada.deviceId]);
    dismissFlags(db, {});
    expect(logFilters(db, {}).flagGroups).toEqual([]);
  });
});
