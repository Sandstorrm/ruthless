import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { type Command, listDockCommands, pendingDockCommands, queueDockCommand, recordDockAck } from "./commands";
import { createDockCode, pairDock, reportDockStatus } from "./docks";
import { onDockAck, scrubSetupTokens } from "./dock-setup";
import {
  clearFamilyPassword, hasFamilyPassword, isTypeablePassword, setFamilyPassword, startTypePassword, TYPE_PASSWORD_MIN_DOCK_VERSION,
} from "./family-password";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";

let db: Db;
let dockId: string;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  dockId = pairDock(db, createDockCode(db).code, { version: 22, platform: "linux" })!.dockId;
});

const reportAs = (version: number, ...tablets: Record<string, unknown>[]) =>
  reportDockStatus(db, dockId, { version, platform: "linux", tablets: tablets.map((t) => ({ adbSerial: String(t.serial), state: "device", ...t })) as never });
const paired = (serial: string | undefined) => pairDevice(db, createPairingToken(db, createUser(db, `U${Math.random()}`).id, { serial }).pairingToken)!.deviceId;
const dispatch = (id: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }): Command | null => queueDockCommand(db, id, input);

describe("the family password", () => {
  it("is saved, reported as set, and cleared", () => {
    expect(hasFamilyPassword(db)).toBe(false);
    setFamilyPassword(db, "p@ss w0rd");
    expect(hasFamilyPassword(db)).toBe(true);
    clearFamilyPassword(db);
    expect(hasFamilyPassword(db)).toBe(false);
  });

  it("only takes what adb can type: printable ASCII, up to 128 characters", () => {
    expect(isTypeablePassword("Aa1! %&'\"\\~")).toBe(true);
    expect(isTypeablePassword("pässword")).toBe(false);
    expect(isTypeablePassword("tab\there")).toBe(false);
    expect(isTypeablePassword("x".repeat(128))).toBe(true);
    expect(isTypeablePassword("x".repeat(129))).toBe(false);
  });
});

describe("startTypePassword", () => {
  it("queues type_password for the Dock that sees the tablet docked, expiring soon", () => {
    const id = paired("T1");
    setFamilyPassword(db, "hunter2");
    reportAs(TYPE_PASSWORD_MIN_DOCK_VERSION, { serial: "T1", charging: true });
    const r = startTypePassword(db, id, dispatch);
    expect(r).toMatchObject({ dockId, command: { type: "type_password", params: { serial: "T1", password: "hunter2" } } });
    const [pending] = pendingDockCommands(db, dockId);
    expect(pending.expiresAt! - Date.now()).toBeLessThanOrEqual(2 * 60_000);
  });

  it("says why it cannot: no such device, no password, not docked, a Dock too old, or none left to ask", () => {
    const id = paired("T1");
    expect(startTypePassword(db, "nope", dispatch)).toEqual({ error: "unknown_device" });
    expect(startTypePassword(db, id, dispatch)).toEqual({ error: "no_password" });
    setFamilyPassword(db, "hunter2");
    expect(startTypePassword(db, id, dispatch)).toEqual({ error: "not_docked" });
    reportAs(TYPE_PASSWORD_MIN_DOCK_VERSION - 1, { serial: "T1", charging: true });
    expect(startTypePassword(db, id, dispatch)).toEqual({ error: "not_docked" });
    reportAs(TYPE_PASSWORD_MIN_DOCK_VERSION, { serial: "T1", charging: true });
    expect(startTypePassword(db, paired(undefined), dispatch)).toEqual({ error: "not_docked" });
    expect(startTypePassword(db, id, () => null)).toEqual({ error: "dock_offline" });
    expect(pendingDockCommands(db, dockId)).toHaveLength(0);
  });
});

describe("the password inside a command", () => {
  const queue = () => {
    const id = paired("T1");
    setFamilyPassword(db, "hunter2");
    reportAs(TYPE_PASSWORD_MIN_DOCK_VERSION, { serial: "T1", charging: true });
    return (startTypePassword(db, id, dispatch) as { command: Command }).command;
  };
  const stored = () => JSON.stringify(listDockCommands(db, dockId).map((c) => c.params));

  it("stays while the command waits, and is gone once the Dock has answered", () => {
    const c = queue();
    expect(scrubSetupTokens(db)).toBe(0);
    expect(stored()).toContain("hunter2");
    onDockAck(db, dockId, recordDockAck(db, dockId, { commandId: c.id, status: "done", ackedAt: Date.now() }));
    expect(stored()).not.toContain("hunter2");
    expect(listDockCommands(db, dockId)[0].params).toMatchObject({ serial: "T1" });
  });

  it("is also gone when the command expires unanswered", () => {
    queue();
    expect(pendingDockCommands(db, dockId, Date.now() + 3 * 60_000)).toHaveLength(0);
    expect(scrubSetupTokens(db)).toBe(1);
    expect(stored()).not.toContain("hunter2");
  });
});
