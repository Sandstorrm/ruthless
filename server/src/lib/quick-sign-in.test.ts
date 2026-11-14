import { beforeEach, describe, expect, it } from "vitest";
import { openDb, sqliteOf, type Db } from "@/db";
import { type Command, listDockCommands, pendingDockCommands, queueDockCommand, recordDockAck } from "./commands";
import { createDockCode, pairDock, reportDockStatus } from "./docks";
import { onDockAck, scrubSetupTokens } from "./dock-setup";
import {
  clearQuickSignIn, hasQuickPassword, isTypeableEmail, isTypeablePassword, quickSignInState, setQuickEmail, setQuickPassword, setQuickSignInEnabled, startTypeEmail, startTypePassword,
  TYPE_EMAIL_MIN_DOCK_VERSION, TYPE_PASSWORD_MIN_DOCK_VERSION,
} from "./quick-sign-in";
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

describe("quick sign in", () => {
  it("keeps an email and a password, reports the email and only whether a password is set, and clears both", () => {
    expect(quickSignInState(db)).toEqual({ enabled: false, email: null, passwordSet: false });
    setQuickPassword(db, "p@ss w0rd");
    setQuickEmail(db, "family@example.com");
    expect(hasQuickPassword(db)).toBe(true);
    expect(quickSignInState(db)).toEqual({ enabled: false, email: "family@example.com", passwordSet: true });
    expect(JSON.stringify(quickSignInState(db))).not.toContain("p@ss");
    clearQuickSignIn(db);
    expect(quickSignInState(db)).toEqual({ enabled: false, email: null, passwordSet: false });
  });

  it("is off until switched on, and clearing the email and password does not switch it off", () => {
    expect(quickSignInState(db).enabled).toBe(false);
    setQuickSignInEnabled(db, true);
    expect(quickSignInState(db).enabled).toBe(true);
    setQuickPassword(db, "x");
    clearQuickSignIn(db);
    expect(quickSignInState(db)).toEqual({ enabled: true, email: null, passwordSet: false });
    setQuickSignInEnabled(db, false);
    expect(quickSignInState(db).enabled).toBe(false);
  });

  it("will not type anything while it is off, even with an email and password saved", () => {
    const id = paired("T1");
    setQuickEmail(db, "family@example.com");
    setQuickPassword(db, "hunter2");
    reportAs(TYPE_EMAIL_MIN_DOCK_VERSION, { serial: "T1", charging: true });
    expect(startTypeEmail(db, id, dispatch)).toEqual({ error: "disabled" });
    expect(startTypePassword(db, id, dispatch)).toEqual({ error: "disabled" });
    expect(pendingDockCommands(db, dockId)).toHaveLength(0);
  });

  it("still finds a password saved before the rename, under its old setting key", () => {
    sqliteOf(db).prepare("insert into settings (key, value) values ('family_password', 'old one')").run();
    expect(hasQuickPassword(db)).toBe(true);
  });

  it("types an email of printable ASCII without spaces, up to 254 characters", () => {
    expect(isTypeableEmail("a.b+c@example.co.uk")).toBe(true);
    expect(isTypeableEmail("a b@example.com")).toBe(false);
    expect(isTypeableEmail("é@example.com")).toBe(false);
    expect(isTypeableEmail("x".repeat(254))).toBe(true);
    expect(isTypeableEmail("x".repeat(255))).toBe(false);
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
  beforeEach(() => setQuickSignInEnabled(db, true));

  it("queues type_password for the Dock that sees the tablet docked, expiring soon", () => {
    const id = paired("T1");
    setQuickPassword(db, "hunter2");
    reportAs(TYPE_PASSWORD_MIN_DOCK_VERSION, { serial: "T1", charging: true });
    const r = startTypePassword(db, id, dispatch);
    expect(r).toMatchObject({ dockId, command: { type: "type_password", params: { serial: "T1", password: "hunter2" } } });
    const [pending] = pendingDockCommands(db, dockId);
    expect(pending.expiresAt! - Date.now()).toBeLessThanOrEqual(2 * 60_000);
  });

  it("says why it cannot: no such device, no password, not docked, a Dock too old, or none left to ask", () => {
    const id = paired("T1");
    expect(startTypePassword(db, "nope", dispatch)).toEqual({ error: "unknown_device" });
    expect(startTypePassword(db, id, dispatch)).toEqual({ error: "nothing_saved" });
    setQuickPassword(db, "hunter2");
    expect(startTypePassword(db, id, dispatch)).toEqual({ error: "not_docked" });
    reportAs(TYPE_PASSWORD_MIN_DOCK_VERSION - 1, { serial: "T1", charging: true });
    expect(startTypePassword(db, id, dispatch)).toEqual({ error: "not_docked" });
    reportAs(TYPE_PASSWORD_MIN_DOCK_VERSION, { serial: "T1", charging: true });
    expect(startTypePassword(db, paired(undefined), dispatch)).toEqual({ error: "not_docked" });
    expect(startTypePassword(db, id, () => null)).toEqual({ error: "dock_offline" });
    expect(pendingDockCommands(db, dockId)).toHaveLength(0);
  });
});

describe("startTypeEmail", () => {
  beforeEach(() => setQuickSignInEnabled(db, true));

  it("queues type_email, with the email in plain sight, for a Dock of version 38 or newer", () => {
    const id = paired("T1");
    setQuickEmail(db, "family@example.com");
    reportAs(TYPE_EMAIL_MIN_DOCK_VERSION - 1, { serial: "T1", charging: true });
    expect(startTypeEmail(db, id, dispatch)).toEqual({ error: "not_docked" }); // a Dock that does not know type_email
    reportAs(TYPE_EMAIL_MIN_DOCK_VERSION, { serial: "T1", charging: true });
    expect(startTypeEmail(db, id, dispatch)).toMatchObject({ dockId, command: { type: "type_email", params: { serial: "T1", email: "family@example.com" } } });
    expect(pendingDockCommands(db, dockId)[0].expiresAt! - Date.now()).toBeLessThanOrEqual(2 * 60_000);
  });

  it("says nothing is saved when there is no email, and does not type the password in its place", () => {
    const id = paired("T1");
    setQuickPassword(db, "hunter2");
    reportAs(TYPE_EMAIL_MIN_DOCK_VERSION, { serial: "T1", charging: true });
    expect(startTypeEmail(db, id, dispatch)).toEqual({ error: "nothing_saved" });
    expect(pendingDockCommands(db, dockId)).toHaveLength(0);
  });
});

describe("the password inside a command", () => {
  beforeEach(() => setQuickSignInEnabled(db, true));

  const queue = () => {
    const id = paired("T1");
    setQuickPassword(db, "hunter2");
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
