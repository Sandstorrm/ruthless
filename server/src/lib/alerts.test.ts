import { beforeEach, describe, expect, it } from "vitest";
import { eq } from "drizzle-orm";
import { openDb, type Db } from "@/db";
import { devices, docks } from "@/db/schema";
import type { components } from "@/generated/schema";
import { checkDocking } from "./docking";
import { createDockCode, pairDock, reportDockStatus } from "./docks";
import { entryHash, GENESIS_HASH, type LogEntry } from "./log-chain";
import { ingestLogs } from "./logs";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy, getSharedPolicy, setSharedPolicy } from "./policies";
import { setTimeZone } from "./zone-time";
import { alertEvent, alertStream, resumeFrom } from "./alerts-stream";
import { deleteOldAlerts, latestAlertId, listAlerts, onAlert, raiseAlert, sweepOfflineDevices, tamperText, OFFLINE_ALERT_MS, type Alert } from "./alerts";

type Rule = components["schemas"]["Rule"];

let db: Db;
let userId: string;
let deviceId: string;
let dockId: string;
const DAY = 24 * 60 * 60 * 1000;
const utc = (s: string) => Date.parse(`${s}Z`);

beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  setTimeZone(db, "UTC");
  userId = createUser(db, "Anna").id;
  deviceId = pairDevice(db, createPairingToken(db, userId, { deviceName: "Galaxy Tab", serial: "T1", now: utc("2026-11-01T10:00:00") }).pairingToken, utc("2026-11-01T10:00:00"))!.deviceId;
  dockId = pairDock(db, createDockCode(db).code, { name: "Hall", version: 70, platform: "linux" })!.dockId;
});

function chain(count: number, type: string, data: Record<string, unknown>, from = 1, prevHash = GENESIS_HASH): LogEntry[] {
  const out: LogEntry[] = [];
  for (let i = 0; i < count; i++) {
    const e = { seq: from + i, ts: 1_700_000_000_000 + i * 1000, bootElapsedMs: 1000 + i * 1000, type, data, prevHash, hash: "" };
    e.hash = entryHash(e);
    out.push(e);
    prevHash = e.hash;
  }
  return out;
}

describe("raiseAlert", () => {
  const input = { kind: "tamper" as const, title: "T", text: "x", dedupeKey: "k" };

  it("stores the alert with an increasing id and tells the listeners", () => {
    const seen: Alert[] = [];
    const off = onAlert((a) => seen.push(a));
    const a = raiseAlert(db, { ...input, userId, deviceId, data: { n: 1 } }, 1000)!;
    const b = raiseAlert(db, { ...input, dedupeKey: "other" }, 2000)!;
    off();
    raiseAlert(db, { ...input, dedupeKey: "third" }, 3000);
    expect(b.id).toBeGreaterThan(a.id);
    expect(a).toMatchObject({ kind: "tamper", category: "tamper", userId, deviceId, createdAt: 1000, data: { n: 1 } });
    expect(seen.map((s) => s.id)).toEqual([a.id, b.id]);
    expect(listAlerts(db).map((s) => s.id)).toEqual([a.id, b.id, b.id + 1]);
  });

  it("skips the same cause inside its window, and raises it again after", () => {
    expect(raiseAlert(db, input, 1000)).not.toBeNull();
    expect(raiseAlert(db, input, 1000 + 60_000)).toBeNull();
    expect(raiseAlert(db, input, 1000 + 11 * 60_000)).not.toBeNull();
    expect(raiseAlert(db, { ...input, dedupeKey: "once", windowMs: Infinity }, 1)).not.toBeNull();
    expect(raiseAlert(db, { ...input, dedupeKey: "once", windowMs: Infinity }, 10 * DAY)).toBeNull();
  });

  it("a listener that throws does not stop the others or the alert", () => {
    const seen: number[] = [];
    const offBad = onAlert(() => { throw new Error("boom"); });
    const off = onAlert((a) => seen.push(a.id));
    expect(raiseAlert(db, input, 1000)).not.toBeNull();
    off();
    offBad();
    expect(seen).toHaveLength(1);
  });

  it("lists since an id, and the newest N when there is none", () => {
    for (let i = 0; i < 5; i++) raiseAlert(db, { ...input, dedupeKey: `k${i}` }, i);
    expect(listAlerts(db, { since: 3 }).map((a) => a.id)).toEqual([4, 5]);
    expect(listAlerts(db, { limit: 2 }).map((a) => a.id)).toEqual([4, 5]);
    expect(latestAlertId(db)).toBe(5);
  });

  it("deletes alerts after 90 days", () => {
    raiseAlert(db, input, 0);
    raiseAlert(db, { ...input, dedupeKey: "new" }, 100 * DAY);
    expect(deleteOldAlerts(db, 100 * DAY)).toBe(1);
    expect(listAlerts(db)).toHaveLength(1);
  });
});

describe("tamper and log chain alerts (on upload)", () => {
  it("raises one alert for a tamper entry, naming the device and User", () => {
    ingestLogs(db, deviceId, chain(1, "tamper", { kind: "blocked_app_foreground", package: "com.game", reason: "daily_limit", state: "hidden" }));
    const [a, ...rest] = listAlerts(db);
    expect(rest).toEqual([]);
    expect(a).toMatchObject({ kind: "tamper", category: "tamper", userId, deviceId, title: "Tamper sign", data: { tamperKind: "blocked_app_foreground", package: "com.game" } });
    expect(a.text).toContain("Galaxy Tab (Anna)");
    expect(a.text).toContain("com.game");
  });

  it("raises nothing for other entries, and not again for a retried upload", () => {
    ingestLogs(db, deviceId, chain(3, "screen", { on: true }));
    expect(listAlerts(db)).toEqual([]);
    const t = chain(1, "tamper", { kind: "admin_disabled" }, 1);
    ingestLogs(db, deviceId, t);
    ingestLogs(db, deviceId, t);
    expect(listAlerts(db)).toHaveLength(1);
  });

  it("makes a bouncing app one alert, but another kind its own", () => {
    ingestLogs(db, deviceId, chain(1, "tamper", { kind: "blocked_app_foreground", package: "com.game" }, 1));
    const second = chain(1, "tamper", { kind: "blocked_app_foreground", package: "com.game" }, 2, ingestLogs(db, deviceId, []).headHash);
    ingestLogs(db, deviceId, second);
    expect(listAlerts(db)).toHaveLength(1);
    ingestLogs(db, deviceId, chain(1, "tamper", { kind: "time_changed", deltaMs: 600_000 }, 3, second[0].hash));
    expect(listAlerts(db).map((a) => a.data.tamperKind)).toEqual(["blocked_app_foreground", "time_changed"]);
  });

  it("raises one alert for the chain problems an upload found", () => {
    ingestLogs(db, deviceId, chain(2, "screen", {}, 1));
    ingestLogs(db, deviceId, chain(2, "screen", {}, 10)); // A gap and a bad previous hash.
    const alerts = listAlerts(db).filter((a) => a.kind === "log_chain");
    expect(alerts).toHaveLength(1);
    expect(alerts[0]).toMatchObject({ category: "logs", userId, deviceId });
    expect(alerts[0].data.count).toBeGreaterThanOrEqual(1);
    expect(alerts[0].text).toContain("gap");
  });

  it("words each tamper kind", () => {
    expect(tamperText({ kind: "time_changed", deltaMs: -300_000 })).toBe("The clock was changed by 5 min.");
    expect(tamperText({ kind: "usb_debugging_changed", enabled: true })).toContain("on");
    expect(tamperText({ kind: "guard_gap", gapMs: 1_200_000 })).toContain("20 min");
    expect(tamperText({ kind: "something_new" })).toBe("Tamper sign: something new.");
  });
});

describe("docking alerts", () => {
  const evening = utc("2026-11-12T21:05:00");
  const docking = (penalty: Rule["params"]): Rule => ({ id: "docking", type: "docking", params: { deadline: "21:00", penalty } });
  const setRule = (penalty: Rule["params"]) => setSharedPolicy(db, { ...getSharedPolicy(db), rules: [docking(penalty)] } as never);
  const see = (now: number) => reportDockStatus(db, dockId, { version: 70, platform: "linux", tablets: [{ adbSerial: "T1", serial: "T1", state: "device", charging: false }] as never }, now);

  it("raises an alert with the penalty for a missed deadline, once", () => {
    setRule({ type: "subtract_time", params: { minutes: 30 } });
    see(evening);
    checkDocking(db, evening);
    checkDocking(db, evening + 60_000);
    const alerts = listAlerts(db).filter((a) => a.kind === "docking_missed");
    expect(alerts).toHaveLength(1);
    expect(alerts[0]).toMatchObject({ category: "docking", userId, deviceId, data: { penalty: { type: "subtract_time", minutes: 30, day: "2026-11-13" } } });
    expect(alerts[0].text).toContain("not docked at 21:00");
    expect(alerts[0].text).toContain("30 min");
  });

  it("says when no penalty was given", () => {
    setRule({ type: "none" });
    see(evening);
    checkDocking(db, evening);
    expect(listAlerts(db).find((a) => a.kind === "docking_missed")!.text).toContain("only logged");
  });

  it("raises nothing when no Dock was online to judge", () => {
    setRule({ type: "restricted_day" });
    db.update(docks).set({ lastSeenAt: evening - 3 * DAY }).run(); // The Dock was last heard from days ago.
    checkDocking(db, evening); // So no Dock is online: not checked.
    expect(listAlerts(db).filter((a) => a.kind === "docking_missed")).toEqual([]);
  });
});

describe("Dock tablet alerts", () => {
  const report = (tablets: object[], now = 1000) => reportDockStatus(db, dockId, { version: 70, platform: "linux", tablets: tablets as never }, now);

  it("raises Set up tablet for a new tablet once, however often the Dock reports", () => {
    report([{ adbSerial: "N1", serial: "N1", state: "device", name: "Ben", model: "SM-X610", accounts: 0 }]);
    report([{ adbSerial: "N1", serial: "N1", state: "device", name: "Ben", model: "SM-X610", accounts: 0 }], 31_000);
    const alerts = listAlerts(db);
    expect(alerts).toHaveLength(1);
    expect(alerts[0]).toMatchObject({ kind: "tablet_new", category: "setup", title: "Set up device", dockId, data: { serial: "N1", need: "new" } });
    expect(alerts[0].text).toContain("Ben");
    expect(alerts[0].text).toContain("Hall");
  });

  it("waits until the tablet is allowed, then raises it", () => {
    report([{ adbSerial: "N1", serial: "N1", state: "unauthorized" }]);
    expect(listAlerts(db)).toEqual([]);
    report([{ adbSerial: "N1", serial: "N1", state: "device", accounts: 0 }], 2000);
    expect(listAlerts(db).map((a) => a.kind)).toEqual(["tablet_new"]);
  });

  it("raises the accounts alert naming the kinds, never the names", () => {
    report([{ adbSerial: "N2", serial: "N2", state: "device", accounts: 1, accountTypes: ["com.google"] }]);
    const [a] = listAlerts(db);
    expect(a).toMatchObject({ kind: "tablet_accounts", category: "setup", data: { serial: "N2", accountTypes: ["com.google"] } });
    expect(a.text).toContain("Google account is signed in");
  });

  it("raises Set up tablet again for a known tablet whose Guard is gone", () => {
    db.update(devices).set({ serial: "T1" }).where(eq(devices.id, deviceId)).run();
    report([{ adbSerial: "T1", serial: "T1", state: "device", accounts: 0 }]);
    expect(listAlerts(db)[0]).toMatchObject({ kind: "tablet_new", title: "Set up device again", userId });
  });

  it("raises nothing for a tablet that is set up", () => {
    db.update(devices).set({ serial: "T1" }).where(eq(devices.id, deviceId)).run();
    report([{ adbSerial: "T1", serial: "T1", state: "device", accounts: 0, deviceOwner: "me.sandstorm.ruthless.guard/.Admin", guardInstalled: true }]);
    expect(listAlerts(db)).toEqual([]);
  });
});

describe("sweepOfflineDevices", () => {
  const seenAt = utc("2026-11-10T10:00:00");
  beforeEach(() => { db.update(devices).set({ lastSeenAt: seenAt }).where(eq(devices.id, deviceId)).run(); });

  it("raises one alert once the device has been away a day, not again for the same stretch", () => {
    expect(sweepOfflineDevices(db, () => false, seenAt + OFFLINE_ALERT_MS - 1)).toEqual([]);
    const [a] = sweepOfflineDevices(db, () => false, seenAt + OFFLINE_ALERT_MS);
    expect(a).toMatchObject({ kind: "device_offline", category: "connection", userId, deviceId });
    expect(sweepOfflineDevices(db, () => false, seenAt + 5 * DAY)).toEqual([]);
  });

  it("raises again when it came back and left again", () => {
    sweepOfflineDevices(db, () => false, seenAt + 2 * DAY);
    db.update(devices).set({ lastSeenAt: seenAt + 3 * DAY }).where(eq(devices.id, deviceId)).run();
    expect(sweepOfflineDevices(db, () => false, seenAt + 5 * DAY)).toHaveLength(1);
  });

  it("skips a connected device, a removed one and one never seen", () => {
    expect(sweepOfflineDevices(db, () => true, seenAt + 9 * DAY)).toEqual([]);
    db.update(devices).set({ removedAt: seenAt }).where(eq(devices.id, deviceId)).run();
    expect(sweepOfflineDevices(db, () => false, seenAt + 9 * DAY)).toEqual([]);
    db.update(devices).set({ removedAt: null, lastSeenAt: null }).where(eq(devices.id, deviceId)).run();
    expect(sweepOfflineDevices(db, () => false, seenAt + 9 * DAY)).toEqual([]);
  });
});

describe("alert stream", () => {
  const text = async (stream: ReadableStream<Uint8Array>, until: (s: string) => boolean) => {
    const reader = stream.getReader();
    const dec = new TextDecoder();
    let s = "";
    while (!until(s)) {
      const { value, done } = await reader.read();
      if (done) break;
      s += dec.decode(value);
    }
    await reader.cancel();
    return s;
  };
  const make = (n: number) => { for (let i = 1; i <= n; i++) raiseAlert(db, { kind: "tamper", title: `T${i}`, text: "x", dedupeKey: `k${i}` }, i); };

  it("sends hello with the latest id and no history when there is no Last-Event-ID", async () => {
    make(3);
    const s = await text(alertStream(db, undefined), (t) => t.includes("event: hello"));
    expect(s).not.toContain("event: alert");
    expect(s).toContain('"latestId":3');
  });

  it("replays the alerts after Last-Event-ID, in order, then says hello", async () => {
    make(4);
    const s = await text(alertStream(db, 2), (t) => t.includes("event: hello"));
    expect(s.indexOf("id: 3\n")).toBeGreaterThan(-1);
    expect(s.indexOf("id: 3\n")).toBeLessThan(s.indexOf("id: 4\n"));
    expect(s).not.toContain("id: 2\n");
    expect(s.indexOf("id: 4\n")).toBeLessThan(s.indexOf("event: hello"));
  });

  it("sends an alert raised while it is open, once", async () => {
    const stream = alertStream(db, 0);
    const done = text(stream, (t) => (t.match(/event: alert/g) ?? []).length >= 1);
    await new Promise((r) => setTimeout(r, 5));
    make(1);
    const s = await done;
    expect((s.match(/event: alert/g) ?? []).length).toBe(1);
    expect(s).toContain('"title":"T1"');
  });

  it("formats an event with the id and the alert as one line of JSON", () => {
    make(1);
    const e = alertEvent(listAlerts(db)[0]);
    expect(e.startsWith("id: 1\nevent: alert\ndata: {")).toBe(true);
    expect(e.endsWith("\n\n")).toBe(true);
    expect(e.split("\n").filter((l) => l.startsWith("data:"))).toHaveLength(1);
  });

  it("reads where to resume from", () => {
    expect(resumeFrom("12", null)).toBe(12);
    expect(resumeFrom(null, "7")).toBe(7);
    expect(resumeFrom("x", "3")).toBe(3);
    expect(resumeFrom(null, null)).toBeUndefined();
  });
});
