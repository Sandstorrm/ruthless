import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { logDockProblems, SAME_PROBLEM_MS } from "./dock-problems";
import { describeEvent } from "./log-format";
import { listLogs } from "./logs";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";

let db: Db;
let device: string;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  device = pairDevice(db, createPairingToken(db, createUser(db, "Ada").id, { serial: "SER1" }).pairingToken)!.deviceId;
});

const command = (type: string) => ({ id: "c1", type, params: { serial: "SER1" }, issuedAt: 0 });
const ack = (status: "done" | "failed", extra: { detail?: string; problems?: string[] } = {}) => ({ commandId: "c1", status, ackedAt: 0, ...extra });
const entries = () => listLogs(db, { deviceId: device, type: "dock_problem", limit: 20 }).map((e) => e.data);

describe("logDockProblems", () => {
  it("writes what a Dock could not set to the device's log", () => {
    expect(logDockProblems(db, command("tune_guard"), ack("done", { problems: ["The device would not set: dark mode."] }), 1000)).toBe(true);
    expect(entries()).toEqual([{ command: "tune_guard", problems: ["The device would not set: dark mode."] }]);
    expect(describeEvent("dock_problem", entries()[0] as Record<string, unknown>, (p) => p)).toMatchObject({ summary: "The device would not set: dark mode.", tone: "bad" });
  });

  it("says the same thing once a day, and a new thing at once", () => {
    const problems = ["The device would not set: dark mode."];
    logDockProblems(db, command("tune_guard"), ack("done", { problems }), 1000);
    expect(logDockProblems(db, command("tune_guard"), ack("done", { problems }), 2000)).toBe(false);
    expect(logDockProblems(db, command("tune_guard"), ack("done", { problems: ["Screenshots are not switched on."] }), 3000)).toBe(true);
    expect(logDockProblems(db, command("tune_guard"), ack("done", { problems: ["Screenshots are not switched on."] }), 3000 + SAME_PROBLEM_MS)).toBe(true);
    expect(entries()).toHaveLength(3);
  });

  it("writes an outright failure only where nobody is watching for it", () => {
    expect(logDockProblems(db, command("pair_tablet"), ack("failed", { detail: "The Guard did not pair." }))).toBe(false);
    expect(logDockProblems(db, command("tune_guard"), ack("failed", { detail: "The Guard is not Device Owner on this device." }))).toBe(true);
    expect(entries()).toEqual([{ command: "tune_guard", problems: ["The Guard is not Device Owner on this device."] }]);
  });

  it("writes nothing for a clean run, another command or a device it does not know", () => {
    expect(logDockProblems(db, command("tune_guard"), ack("done"))).toBe(false);
    expect(logDockProblems(db, command("rotate_token"), ack("done", { problems: ["x"] }))).toBe(false);
    expect(logDockProblems(db, { ...command("tune_guard"), params: { serial: "OTHER" } }, ack("done", { problems: ["x"] }))).toBe(false);
    expect(logDockProblems(db, null, ack("done", { problems: ["x"] }))).toBe(false);
    expect(entries()).toEqual([]);
  });
});
