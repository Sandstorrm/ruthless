import { beforeEach, describe, expect, it } from "vitest";
import { eq } from "drizzle-orm";
import { openDb, type Db } from "@/db";
import { devices, docks, logEntries, penalties } from "@/db/schema";
import type { components } from "@/generated/schema";
import { cancelPenalty, checkDocking, dockingStatus, penaltiesFor, setDockingEnabled, syncDocked, DOCK_GAP_MS } from "./docking";
import { createDockCode, pairDock, reportDockStatus } from "./docks";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy, getSharedPolicy, setSharedPolicy, setUserPolicy, buildBundle } from "./policies";
import { setTimeZone } from "./zone-time";

type Rule = components["schemas"]["Rule"];

let db: Db;
let dockId: string;
let userId: string;
let deviceId: string;
const utc = (s: string) => Date.parse(`${s}Z`);

beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  setTimeZone(db, "UTC");
  dockId = pairDock(db, createDockCode(db).code, { version: 33, platform: "linux" })!.dockId;
  userId = createUser(db, "Anna").id;
  const { pairingToken } = createPairingToken(db, userId, { deviceName: "Anna tablet", serial: "T1", now: utc("2026-11-01T10:00:00") });
  deviceId = pairDevice(db, pairingToken, utc("2026-11-01T10:00:00"))!.deviceId;
});

const docking = (over: Record<string, unknown> = {}, penalty: Rule["params"] = { type: "restricted_day" }): Rule =>
  ({ id: "docking", type: "docking", params: { deadline: "21:00", penalty, ...over } });
const setRules = (...rules: Rule[]) => setSharedPolicy(db, { ...getSharedPolicy(db), rules } as never);
/** The Dock reports its tablets at [now]; the Dock counts as just seen. */
const see = (now: number, ...tablets: { serial: string; charging: boolean }[]) =>
  reportDockStatus(db, dockId, { version: 33, platform: "linux", tablets: tablets.map((t) => ({ adbSerial: t.serial, state: "device", ...t })) as never }, now);
const row = () => db.select().from(devices).where(eq(devices.id, deviceId)).get()!;
const logTypes = () => db.select().from(logEntries).where(eq(logEntries.deviceId, deviceId)).all().map((e) => e.type);

describe("syncDocked", () => {
  it("starts the stay when a Dock first sees the tablet charging", () => {
    see(utc("2026-11-12T20:00:00"), { serial: "T1", charging: true });
    expect(syncDocked(db, utc("2026-11-12T20:00:00"))).toBe(1);
    expect(row().dockedSince).toBe(utc("2026-11-12T20:00:00"));
  });

  it("keeps the stay through a short gap and ends it after a long one", () => {
    const t0 = utc("2026-11-12T20:00:00");
    see(t0, { serial: "T1", charging: true });
    syncDocked(db, t0);
    see(t0 + 30_000, { serial: "T1", charging: false });
    expect(syncDocked(db, t0 + 30_000)).toBe(0);
    expect(row().dockedSince).toBe(t0);
    see(t0 + 60_000, { serial: "T1", charging: true }); // Back in time.
    syncDocked(db, t0 + 60_000);
    expect(row()).toMatchObject({ dockedSince: t0, undockedSince: null });
    see(t0 + 100_000, { serial: "T1", charging: false });
    syncDocked(db, t0 + 100_000);
    expect(syncDocked(db, t0 + 100_000 + DOCK_GAP_MS)).toBe(1);
    expect(row().dockedSince).toBeNull();
  });

  it("changes nothing while no Dock is online", () => {
    const t0 = utc("2026-11-12T20:00:00");
    see(t0, { serial: "T1", charging: true });
    syncDocked(db, t0);
    expect(syncDocked(db, t0 + 60 * 60 * 1000)).toBe(0); // An hour on, the Dock has not reported again.
    expect(row().dockedSince).toBe(t0);
  });

  it("gives the User's devices a new bundle, which carries the docked state to the Guard", () => {
    const before = buildBundle(db, userId)!.bundleVersion;
    see(utc("2026-11-12T20:00:00"), { serial: "T1", charging: true });
    syncDocked(db, utc("2026-11-12T20:00:00"));
    expect(buildBundle(db, userId)!.bundleVersion).toBeGreaterThan(before);
  });
});

describe("checkDocking", () => {
  const evening = utc("2026-11-12T21:05:00"); // Just after the deadline.

  it("finds a tablet that was docked before the deadline fine", () => {
    setRules(docking());
    see(utc("2026-11-12T20:00:00"), { serial: "T1", charging: true });
    syncDocked(db, utc("2026-11-12T20:00:00"));
    see(evening, { serial: "T1", charging: true });
    expect(checkDocking(db, evening)).toEqual([{ deviceId, ruleId: "docking", result: "docked" }]);
    expect(penaltiesFor(db, deviceId, evening)).toEqual([]);
    expect(logTypes()).toContain("docking_checked");
  });

  it("penalises a tablet docked only after the deadline, for the next counting day", () => {
    setRules(docking({}, { type: "subtract_time", params: { minutes: 30 } }));
    see(utc("2026-11-12T21:02:00"), { serial: "T1", charging: true });
    syncDocked(db, utc("2026-11-12T21:02:00"));
    expect(checkDocking(db, evening)).toEqual([{ deviceId, ruleId: "docking", result: "missed" }]);
    expect(penaltiesFor(db, deviceId, evening)).toMatchObject([{ day: "2026-11-13", type: "subtract_time", minutes: 30 }]);
    expect(logTypes()).toEqual(expect.arrayContaining(["docking_checked", "penalty_given"]));
  });

  it("checks each deadline once", () => {
    setRules(docking());
    see(evening, { serial: "T1", charging: false });
    expect(checkDocking(db, evening)).toHaveLength(1);
    expect(checkDocking(db, evening + 60_000)).toEqual([]);
    expect(db.select().from(penalties).all()).toHaveLength(1);
  });

  it("with a stay, waits until it is over and needs the tablet docked all through", () => {
    setRules(docking({ durationMinutes: 60 }));
    see(utc("2026-11-12T20:00:00"), { serial: "T1", charging: true });
    syncDocked(db, utc("2026-11-12T20:00:00"));
    expect(checkDocking(db, utc("2026-11-12T21:30:00"))).toEqual([]); // Not due before 22:00.
    see(utc("2026-11-12T22:01:00"), { serial: "T1", charging: true });
    expect(checkDocking(db, utc("2026-11-12T22:01:00"))).toMatchObject([{ result: "docked" }]);
  });

  it("with a stay, a gap in the middle is a miss", () => {
    setRules(docking({ durationMinutes: 60 }));
    see(utc("2026-11-12T20:00:00"), { serial: "T1", charging: true });
    syncDocked(db, utc("2026-11-12T20:00:00"));
    see(utc("2026-11-12T21:20:00"), { serial: "T1", charging: false });
    syncDocked(db, utc("2026-11-12T21:20:00"));
    syncDocked(db, utc("2026-11-12T21:30:00"));
    see(utc("2026-11-12T21:40:00"), { serial: "T1", charging: true });
    syncDocked(db, utc("2026-11-12T21:40:00")); // A new stay starts at 21:40, after the deadline.
    see(utc("2026-11-12T22:01:00"), { serial: "T1", charging: true });
    expect(checkDocking(db, utc("2026-11-12T22:01:00"))).toMatchObject([{ result: "missed" }]);
  });

  it("does not judge what it cannot see: no Dock online, or a device no Dock knows", () => {
    setRules(docking());
    db.update(docks).set({ lastSeenAt: evening - 3600_000 }).run(); // The Dock's last report is long ago.
    expect(checkDocking(db, evening)).toMatchObject([{ result: "not_checked" }]);
    expect(penaltiesFor(db, deviceId, evening)).toEqual([]);

    db.delete(penalties).run();
    see(utc("2026-11-13T21:00:30"), { serial: "T1", charging: true });
    db.update(devices).set({ serial: null }).where(eq(devices.id, deviceId)).run();
    expect(checkDocking(db, utc("2026-11-13T21:05:00"))).toMatchObject([{ result: "not_checked" }]);
  });

  it("leaves out devices with docking switched off, and ones paired after the deadline", () => {
    setRules(docking());
    see(evening, { serial: "T1", charging: false });
    setDockingEnabled(db, deviceId, false);
    expect(checkDocking(db, evening)).toEqual([]);
    setDockingEnabled(db, deviceId, true);
    db.update(devices).set({ pairedAt: utc("2026-11-12T21:03:00") }).where(eq(devices.id, deviceId)).run();
    expect(checkDocking(db, evening)).toEqual([]);
  });

  it("skips a deadline that is long past, as when the Server was down", () => {
    setRules(docking());
    see(utc("2026-11-13T02:00:00"), { serial: "T1", charging: false });
    expect(checkDocking(db, utc("2026-11-13T02:00:00"))).toEqual([]);
  });

  it("applies a User's own rule over the shared one, and the User can switch it off", () => {
    setRules(docking());
    setUserPolicy(db, userId, { rules: [{ ...docking(), enabled: false }] } as never);
    see(evening, { serial: "T1", charging: false });
    expect(checkDocking(db, evening)).toEqual([]);
  });

  it("works from the counting day, not the calendar, for a deadline after midnight", () => {
    setRules(docking({ deadline: "02:00" }));
    see(utc("2026-11-13T02:05:00"), { serial: "T1", charging: false });
    checkDocking(db, utc("2026-11-13T02:05:00"));
    // 02:00 on the 13th is still the day that began on the 12th at 04:00, so the penalty is for the 13th's day.
    expect(penaltiesFor(db, deviceId, utc("2026-11-13T02:05:00"))).toMatchObject([{ day: "2026-11-13" }]);
  });

  it("logs a miss but gives no penalty when the rule says none", () => {
    setRules(docking({}, { type: "none" }));
    see(evening, { serial: "T1", charging: false });
    expect(checkDocking(db, evening)).toEqual([{ deviceId, ruleId: "docking", result: "missed" }]);
    expect(penaltiesFor(db, deviceId, evening)).toEqual([]);
    expect(logTypes()).toContain("docking_checked");
    expect(logTypes()).not.toContain("penalty_given");
  });

  it("ignores a subtract_time penalty with no minutes and a rule with a bad time", () => {
    setRules(docking({}, { type: "subtract_time" }), { id: "bad", type: "docking", params: { deadline: "late", penalty: { type: "restricted_day" } } });
    see(evening, { serial: "T1", charging: false });
    checkDocking(db, evening);
    expect(penaltiesFor(db, deviceId, evening)).toEqual([]);
  });
});

describe("penalties", () => {
  it("can be taken back, which leaves a record and a new bundle version", () => {
    setRules(docking());
    see(utc("2026-11-12T21:05:00"), { serial: "T1", charging: false });
    checkDocking(db, utc("2026-11-12T21:05:00"));
    const id = penaltiesFor(db, deviceId, utc("2026-11-12T21:05:00"))[0].id;
    const before = buildBundle(db, userId)!.bundleVersion;
    expect(cancelPenalty(db, id)).toBe(true);
    expect(penaltiesFor(db, deviceId, utc("2026-11-12T21:05:00"))).toEqual([]);
    expect(buildBundle(db, userId)!.bundleVersion).toBeGreaterThan(before);
    expect(logTypes()).toContain("penalty_cancelled");
    expect(cancelPenalty(db, id)).toBe(false);
  });

  it("only hands out recent days", () => {
    db.insert(penalties).values({ id: "old", deviceId, day: "2026-10-01", type: "restricted_day", createdAt: 1 }).run();
    expect(penaltiesFor(db, deviceId, utc("2026-11-12T12:00:00"))).toEqual([]);
  });

  it("shows the panel the state and the latest checks", () => {
    setRules(docking());
    see(utc("2026-11-12T21:05:00"), { serial: "T1", charging: false });
    checkDocking(db, utc("2026-11-12T21:05:00"));
    expect(dockingStatus(db, deviceId, utc("2026-11-12T21:05:00"))).toMatchObject({ enabled: true, dockedSince: null, checks: [{ result: "missed" }], penalties: [{ type: "restricted_day" }] });
  });
});
