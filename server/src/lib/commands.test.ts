import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { deleteOldCommands, expireCommands, listCommands, pendingCommands, queueCommand, recordAck } from "./commands";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";
import { unregisterDevice } from "./unregister";

let db: Db;
let a: string;
let b: string;

beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  const ada = createUser(db, "Ada").id;
  a = pairDevice(db, createPairingToken(db, ada).pairingToken)!.deviceId;
  b = pairDevice(db, createPairingToken(db, ada).pairingToken)!.deviceId;
});

const ack = (commandId: string, status: "done" | "failed" | "rejected" | "expired" = "done", ackedAt = 5000) => ({ commandId, status, ackedAt });

describe("command queue", () => {
  it("queues in order and hands out only the pending ones for that device", () => {
    const one = queueCommand(db, a, { type: "sync_policy" }, 1000)!;
    const two = queueCommand(db, a, { type: "find_it", params: { seconds: 5 } }, 1000)!;
    queueCommand(db, b, { type: "sync_policy" }, 1000);
    expect(pendingCommands(db, a, 2000)).toEqual([one, two]);
    expect(one.id).not.toBe(two.id);
    expect(two.params).toEqual({ seconds: 5 });
  });

  it("refuses a device that is unknown or removed", () => {
    expect(queueCommand(db, "nope", { type: "sync_policy" })).toBeNull();
    unregisterDevice(db, a);
    expect(queueCommand(db, a, { type: "sync_policy" })).toBeNull();
  });

  it("keeps a command pending until its ack, and the first ack wins", () => {
    const c = queueCommand(db, a, { type: "sync_policy" }, 1000)!;
    expect(recordAck(db, a, ack(c.id, "failed"))).toBe(true);
    expect(recordAck(db, a, ack(c.id, "done"))).toBe(false);
    expect(pendingCommands(db, a)).toEqual([]);
    expect(listCommands(db, a)[0]).toMatchObject({ id: c.id, status: "failed", ackedAt: 5000 });
  });

  it("ignores acks for unknown commands and for another device's", () => {
    const c = queueCommand(db, a, { type: "sync_policy" }, 1000)!;
    expect(recordAck(db, b, ack(c.id))).toBe(false);
    expect(recordAck(db, a, ack("unknown"))).toBe(false);
    expect(pendingCommands(db, a)).toHaveLength(1);
  });

  it("expires commands that ran out of time, without touching the rest", () => {
    const late = queueCommand(db, a, { type: "find_it", expiresAt: 3000 }, 1000)!;
    const open = queueCommand(db, a, { type: "sync_policy" }, 1000)!;
    expect(pendingCommands(db, a, 3000)).toEqual([open]);
    expect(listCommands(db, a).find((c) => c.id === late.id)).toMatchObject({ status: "expired", ackedAt: 3000 });
    expect(expireCommands(db, 9000)).toBe(0);
  });

  it("deletes finished commands after 90 days but keeps pending ones", () => {
    const done = queueCommand(db, a, { type: "sync_policy" }, 1000)!;
    recordAck(db, a, ack(done.id, "done", 1000));
    queueCommand(db, a, { type: "sync_policy" }, 1000);
    expect(deleteOldCommands(db, 1000 + 91 * 24 * 60 * 60 * 1000)).toBe(1);
    expect(pendingCommands(db, a)).toHaveLength(1);
  });
});
