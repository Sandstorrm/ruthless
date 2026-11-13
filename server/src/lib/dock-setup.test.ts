import { beforeEach, describe, expect, it } from "vitest";
import { openDb, sqliteOf, type Db } from "@/db";
import { devices } from "@/db/schema";
import { type Command, pendingDockCommands, queueDockCommand, recordDockAck } from "./commands";
import { onDockAck, startInstall, startPair, startSetup, type SetupRequest } from "./dock-setup";
import { setHeartbeatMs } from "./heartbeat";
import { deviceCards, dockedSerials } from "./panel";
import { canSetUp, showOnHome, tabletNeed } from "./dock-need";
import { tabletCards } from "./dock-tablets";
import { dockUninstalls, startUninstall, UNINSTALL_MIN_DOCK_VERSION } from "./dock-uninstall";
import { createDockCode, pairDock, reportDockStatus } from "./docks";
import { pairDevice } from "./pairing";
import { createPairingToken } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";

let db: Db;
let dockId: string;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  dockId = pairDock(db, createDockCode(db).code, { version: 22, platform: "linux" })!.dockId;
});

const GUARD = "me.sandstorm.ruthless.guard/.GuardAdminReceiver";
const reportAs = (version: number, ...tablets: Record<string, unknown>[]) =>
  reportDockStatus(db, dockId, { version, platform: "linux", tablets: tablets.map((t) => ({ adbSerial: String(t.serial), state: "device", ...t })) as never });
const report = (...tablets: Record<string, unknown>[]) => reportAs(22, ...tablets);
const dispatch = (id: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }): Command | null => queueDockCommand(db, id, input);
const request = (over: Partial<SetupRequest> = {}): SetupRequest => ({
  dockId, serial: "T1", deviceName: "Ada tablet", serverUrl: "http://s:3000", apkUrl: "http://s:3000/v1/guard.apk", apkSha256: "ab".repeat(32), ...over,
});

describe("tabletNeed", () => {
  const base = { state: "device" as const, accounts: 0, deviceOwner: null, busy: null, known: null };
  it("works out what each tablet needs, most blocking first", () => {
    expect(tabletNeed({ ...base, state: "unauthorized" })).toBe("allow");
    expect(tabletNeed({ ...base, state: "no_debugging" })).toBe("no_debugging");
    expect(canSetUp("no_debugging")).toBe(false);
    expect(tabletNeed({ ...base, state: "adb_blocked" })).toBe("adb_blocked");
    expect(canSetUp("adb_blocked")).toBe(false);
    expect(tabletNeed({ ...base, state: "offline" })).toBe("offline");
    expect(tabletNeed({ ...base, busy: "Installing" })).toBe("busy");
    expect(tabletNeed({ ...base, deviceOwner: GUARD })).toBe("set_up");
    expect(tabletNeed({ ...base, deviceOwner: "com.other/.Admin" })).toBe("foreign_owner");
    expect(tabletNeed({ ...base, accounts: 2 })).toBe("accounts");
    expect(tabletNeed({ ...base, known: { id: "d", name: "n", userId: "u" } })).toBe("reprovision");
    expect(tabletNeed(base)).toBe("new");
    expect(tabletNeed({ ...base, accounts: null })).toBe("new");
  });
});

describe("showOnHome", () => {
  it("keeps every detected tablet on Home until it is paired with a User", () => {
    const known = { id: "d", name: "n", userId: "u" };
    for (const need of ["allow", "no_debugging", "adb_blocked", "offline", "busy", "foreign_owner", "accounts", "reprovision", "new"] as const) {
      expect(showOnHome({ need, known: null })).toBe(true);
      expect(showOnHome({ need, known })).toBe(true);
    }
    expect(showOnHome({ need: "set_up", known: null })).toBe(true); // Guard installed, paired with nobody
    expect(showOnHome({ need: "set_up", known })).toBe(false); // on its User's card
  });
});

describe("startSetup", () => {
  it("queues setup_tablet for the Dock with a pairing token tied to the tablet", () => {
    report({ serial: "T1" });
    const user = createUser(db, "Ada");
    const r = startSetup(db, request({ userId: user.id }), dispatch, true);
    if ("error" in r) throw new Error(r.error);
    const [cmd] = pendingDockCommands(db, dockId);
    expect(cmd).toMatchObject({ id: r.command.id, type: "setup_tablet" });
    expect(cmd.params).toMatchObject({ serial: "T1", serverUrl: "http://s:3000", apkSha256: "ab".repeat(32), deviceName: "Ada tablet", userId: user.id });
    const paired = pairDevice(db, (cmd.params as { pairingToken: string }).pairingToken)!;
    expect(paired.userId).toBe(user.id);
    expect(db.select().from(devices).get()).toMatchObject({ serial: "T1", name: "Ada tablet" });
    expect(tabletCards(db, dockId)[0].known?.id).toBe(paired.deviceId);
  });

  it("keeps the name a tablet gives itself, which the panel shows in place of its model", () => {
    report({ serial: "T1", name: "Anna", model: "SM-X610" });
    expect(tabletCards(db, dockId)[0]).toMatchObject({ name: "Anna", model: "SM-X610" });
    report({ serial: "T1", model: "SM-X610" });
    expect(tabletCards(db, dockId)[0].name).toBeNull();
  });

  it("refuses a tablet that is plugged in with USB debugging off, and stores the state the Dock sent", () => {
    report({ serial: "T1", state: "no_debugging" });
    expect(tabletCards(db, dockId)[0]).toMatchObject({ state: "no_debugging", need: "no_debugging" });
    expect(startSetup(db, request(), dispatch, true)).toEqual({ error: "not_ready", need: "no_debugging" });
  });

  it("makes a new User only after the checks pass", () => {
    report({ serial: "T1", accounts: 1 });
    expect(startSetup(db, request({ newUserName: "Bo" }), dispatch, true)).toEqual({ error: "not_ready", need: "accounts" });
    expect(sqliteOf(db).prepare("select count(*) n from users").get()).toEqual({ n: 0 });
    report({ serial: "T1" });
    const r = startSetup(db, request({ newUserName: "Bo" }), dispatch, true);
    expect("error" in r).toBe(false);
    expect(sqliteOf(db).prepare("select name from users").all()).toEqual([{ name: "Bo" }]);
  });

  it("refuses an offline Dock, an unknown tablet, a taken name, an unknown User and no User", () => {
    report({ serial: "T1" });
    createUser(db, "Ada");
    expect(startSetup(db, request({ newUserName: "Bo" }), dispatch, false)).toEqual({ error: "dock_offline" });
    expect(startSetup(db, request({ serial: "nope", newUserName: "Bo" }), dispatch, true)).toEqual({ error: "tablet_not_found" });
    expect(startSetup(db, request({ newUserName: "Ada" }), dispatch, true)).toEqual({ error: "name_taken" });
    expect(startSetup(db, request({ userId: "nobody" }), dispatch, true)).toEqual({ error: "unknown_user" });
    expect(startSetup(db, request(), dispatch, true)).toEqual({ error: "user_required" });
  });

  it("only replaces devices that belong to the chosen User", () => {
    report({ serial: "T1" });
    const ada = createUser(db, "Ada");
    const bo = createUser(db, "Bo");
    const theirs = pairDevice(db, createPairingToken(db, bo.id).pairingToken)!;
    expect(startSetup(db, request({ userId: ada.id, replaceDeviceIds: [theirs.deviceId] }), dispatch, true)).toEqual({ error: "bad_replace" });
    expect(startSetup(db, request({ newUserName: "Cy", replaceDeviceIds: [theirs.deviceId] }), dispatch, true)).toEqual({ error: "bad_replace" });
  });

  it("offers set up again for a wiped tablet the Server already knows", () => {
    report({ serial: "T1" });
    const user = createUser(db, "Ada");
    const first = startSetup(db, request({ userId: user.id }), dispatch, true);
    if ("error" in first) throw new Error(first.error);
    const token = (pendingDockCommands(db, dockId)[0].params as { pairingToken: string }).pairingToken;
    pairDevice(db, token);
    expect(tabletCards(db, dockId)[0].need).toBe("reprovision");
    expect("error" in startSetup(db, request({ userId: user.id }), dispatch, true)).toBe(false);
  });
});

describe("a setup's ack", () => {
  function setup(replace?: string[]) {
    report({ serial: "T1" });
    const user = createUser(db, "Ada");
    const r = startSetup(db, request({ userId: user.id, replaceDeviceIds: replace }), dispatch, true);
    if ("error" in r) throw new Error(r.error);
    return { id: r.command.id, user };
  }
  const params = (id: string) => JSON.parse((sqliteOf(db).prepare("select params from commands where id = ?").get(id) as { params: string }).params);

  it("drops the pairing token once it is done", () => {
    const { id } = setup();
    expect(params(id).pairingToken).toBeTruthy();
    onDockAck(db, dockId, recordDockAck(db, dockId, { commandId: id, status: "done", ackedAt: 1 }));
    expect(params(id).pairingToken).toBeUndefined();
    expect(params(id).serial).toBe("T1");
  });

  it("drops it when the setup failed, too", () => {
    const { id } = setup();
    onDockAck(db, dockId, recordDockAck(db, dockId, { commandId: id, status: "failed", ackedAt: 1, detail: "accounts" }));
    expect(params(id).pairingToken).toBeUndefined();
  });

  it("removes the replaced devices only when the new one paired", () => {
    const ada = createUser(db, "Ada");
    const old = pairDevice(db, createPairingToken(db, ada.id).pairingToken)!;
    report({ serial: "T1" });
    const r = startSetup(db, request({ userId: ada.id, replaceDeviceIds: [old.deviceId] }), dispatch, true);
    if ("error" in r) throw new Error(r.error);
    const removalPending = () => (sqliteOf(db).prepare("select removal_requested_at r from devices where id = ?").get(old.deviceId) as { r: number | null }).r;
    onDockAck(db, dockId, recordDockAck(db, dockId, { commandId: r.command.id, status: "failed", ackedAt: 1 }));
    expect(removalPending()).toBeNull();
    // A fresh attempt that succeeds.
    const r2 = startSetup(db, request({ userId: ada.id, replaceDeviceIds: [old.deviceId] }), dispatch, true);
    if ("error" in r2) throw new Error(r2.error);
    onDockAck(db, dockId, recordDockAck(db, dockId, { commandId: r2.command.id, status: "done", ackedAt: 2 }));
    expect(removalPending()).not.toBeNull();
  });

  it("tells the caller about each replaced device it asked to remove, so a docked one can be uninstalled", () => {
    const ada = createUser(db, "Ada");
    const old = pairDevice(db, createPairingToken(db, ada.id, { serial: "T-OLD" }).pairingToken)!;
    reportAs(UNINSTALL_MIN_DOCK_VERSION, { serial: "T1" }, { serial: "T-OLD", charging: true });
    const r = startSetup(db, request({ userId: ada.id, replaceDeviceIds: [old.deviceId] }), dispatch, true);
    if ("error" in r) throw new Error(r.error);
    const told: string[] = [];
    onDockAck(db, dockId, recordDockAck(db, dockId, { commandId: r.command.id, status: "done", ackedAt: 2 }), (id) => {
      told.push(id);
      startUninstall(db, id, dispatch);
    });
    expect(told).toEqual([old.deviceId]);
    expect(pendingDockCommands(db, dockId).map((c) => [c.type, (c.params as { serial: string }).serial])).toContainEqual(["uninstall_guard", "T-OLD"]);
  });

  it("ignores another Dock's ack", () => {
    const { id } = setup();
    const other = pairDock(db, createDockCode(db).code, { version: 22, platform: "linux" })!.dockId;
    expect(recordDockAck(db, other, { commandId: id, status: "done", ackedAt: 1 })).toBeNull();
    expect(pendingDockCommands(db, dockId)).toHaveLength(1);
  });
});

describe("install and pair as two steps", () => {
  const install = { dockId: "", serial: "T1", apkUrl: "http://s/apk", apkSha256: "ab".repeat(32) };
  const pairReq = (userId: string) => ({ dockId, serial: "T1", userId, deviceName: "Ada tablet", serverUrl: "http://s:3010" });

  it("queues install_guard for a tablet that needs the Guard, and not for one that has it", () => {
    report({ serial: "T1" });
    const r = startInstall(db, { ...install, dockId }, dispatch, true);
    expect("error" in r).toBe(false);
    expect(pendingDockCommands(db, dockId)[0]).toMatchObject({ type: "install_guard", params: { serial: "T1", apkSha256: "ab".repeat(32) } });
    report({ serial: "T1", deviceOwner: GUARD });
    expect(startInstall(db, { ...install, dockId }, dispatch, true)).toEqual({ error: "not_ready", need: "set_up" });
    expect(startInstall(db, { ...install, dockId }, dispatch, false)).toEqual({ error: "dock_offline" });
  });

  it("queues pair_tablet for a tablet that has the Guard, with a token that links its serial", () => {
    report({ serial: "T1", deviceOwner: GUARD });
    const user = createUser(db, "Ada");
    const r = startPair(db, pairReq(user.id), dispatch, true);
    if ("error" in r) throw new Error(r.error);
    const [cmd] = pendingDockCommands(db, dockId);
    expect(cmd).toMatchObject({ type: "pair_tablet", params: { serial: "T1", force: true, serverUrl: "http://s:3010" } });
    const paired = pairDevice(db, (cmd.params as { pairingToken: string }).pairingToken)!;
    expect(paired.userId).toBe(user.id);
    expect(db.select().from(devices).get()).toMatchObject({ serial: "T1", name: "Ada tablet" });
  });

  it("refuses to pair a tablet without the Guard, one already linked to a device, or for an unknown User", () => {
    const user = createUser(db, "Ada");
    report({ serial: "T1" });
    expect(startPair(db, pairReq(user.id), dispatch, true)).toEqual({ error: "not_ready", need: "new" });
    report({ serial: "T1", deviceOwner: GUARD });
    expect(startPair(db, pairReq("nobody"), dispatch, true)).toEqual({ error: "unknown_user" });
    const first = startPair(db, pairReq(user.id), dispatch, true);
    if ("error" in first) throw new Error(first.error);
    pairDevice(db, (pendingDockCommands(db, dockId)[0].params as { pairingToken: string }).pairingToken);
    expect(startPair(db, pairReq(user.id), dispatch, true)).toEqual({ error: "already_paired" });
  });

  it("removes the pairing token when a pair_tablet is answered", () => {
    report({ serial: "T1", deviceOwner: GUARD });
    const r = startPair(db, pairReq(createUser(db, "Ada").id), dispatch, true);
    if ("error" in r) throw new Error(r.error);
    onDockAck(db, dockId, recordDockAck(db, dockId, { commandId: r.command.id, status: "failed", ackedAt: 1 }));
    expect(sqliteOf(db).prepare("select params from commands where id = ?").get(r.command.id)).not.toMatchObject({ params: expect.stringContaining("pairingToken") });
  });
});

describe("removing a docked device", () => {
  const paired = (serial: string | undefined) => pairDevice(db, createPairingToken(db, createUser(db, `U${Math.random()}`).id, { serial }).pairingToken)!.deviceId;

  it("queues uninstall_guard for the Dock that sees the tablet docked, and tells the Guard to leave the uninstall to it", () => {
    const id = paired("T1");
    reportAs(UNINSTALL_MIN_DOCK_VERSION, { serial: "T1", charging: true });
    expect(dockUninstalls(db, id)).toBe(true);
    const c = startUninstall(db, id, dispatch);
    expect(c).toMatchObject({ type: "uninstall_guard", params: { serial: "T1" } });
    expect(pendingDockCommands(db, dockId)).toHaveLength(1);
    expect(pendingDockCommands(db, dockId)[0].expiresAt).toBeGreaterThan(Date.now());
  });

  it("does nothing for a device that is not docked: not charging, not seen, no serial, or its Dock is quiet", () => {
    const id = paired("T1");
    reportAs(UNINSTALL_MIN_DOCK_VERSION, { serial: "T1", charging: false });
    expect(startUninstall(db, id, dispatch)).toBeNull();
    expect(dockUninstalls(db, id)).toBe(false);
    reportAs(UNINSTALL_MIN_DOCK_VERSION, { serial: "OTHER", charging: true });
    expect(startUninstall(db, id, dispatch)).toBeNull();
    expect(startUninstall(db, paired(undefined), dispatch)).toBeNull();
    reportAs(UNINSTALL_MIN_DOCK_VERSION, { serial: "T1", charging: true });
    expect(startUninstall(db, id, dispatch, Date.now() + 60 * 60_000)).toBeNull();
    expect(pendingDockCommands(db, dockId)).toHaveLength(0);
  });

  it("leaves a Dock too old to know the command out: the Guard asks for the uninstall itself", () => {
    const id = paired("T1");
    reportAs(UNINSTALL_MIN_DOCK_VERSION - 1, { serial: "T1", charging: true });
    expect(deviceCards(db)[0].docked).toBe(true); // Docked for display, whatever its version.
    expect(dockUninstalls(db, id)).toBe(false);
    expect(startUninstall(db, id, dispatch)).toBeNull();
    expect(pendingDockCommands(db, dockId)).toHaveLength(0);
  });
});

describe("docked", () => {
  it("is a device whose tablet an online Dock sees, answering and charging", () => {
    const user = createUser(db, "Ada");
    const token = createPairingToken(db, user.id, { serial: "T1" }).pairingToken;
    pairDevice(db, token);
    const docked = () => deviceCards(db)[0].docked;
    report({ serial: "T1", charging: false });
    expect(docked()).toBe(false);
    report({ serial: "T1", charging: true });
    expect(docked()).toBe(true);
    expect([...dockedSerials(db)]).toEqual(["T1"]);
    report({ serial: "T1", charging: true, state: "offline" });
    expect(docked()).toBe(false);
    report({ serial: "OTHER", charging: true });
    expect(docked()).toBe(false);
    report({ serial: "T1", charging: true });
    // A Dock that went quiet counts as offline after as long as a device would: two and a half heartbeats (12.5 min by default).
    expect(dockedSerials(db, Date.now() + 12 * 60_000).size).toBe(1);
    expect(dockedSerials(db, Date.now() + 13 * 60_000).size).toBe(0);
    setHeartbeatMs(db, 20 * 60_000);
    expect(dockedSerials(db, Date.now() + 40 * 60_000).size).toBe(1);
    expect(dockedSerials(db, Date.now() + 51 * 60_000).size).toBe(0);
  });
});
