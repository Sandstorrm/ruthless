import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { logEntries } from "@/db/schema";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";
import { usageHistory, usageHours } from "./usage-history";
import { setTimeZone } from "./zone-time";

let db: Db;
let userId: string;
let a: string;
let b: string;
let seq = 0;

const at = (iso: string) => Date.parse(`${iso}Z`);
const MIN = 60_000;

function session(deviceId: string, app: string, start: string, end: string, durationMs = at(end) - at(start)) {
  db.insert(logEntries).values({
    deviceId, seq: ++seq, ts: at(end), type: "app_usage", data: JSON.stringify({ package: app, startTs: at(start), endTs: at(end), durationMs }),
    prevHash: "", hash: "", receivedAt: at(end),
  }).run();
}

beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  setTimeZone(db, "UTC");
  userId = createUser(db, "Ada").id;
  a = pairDevice(db, createPairingToken(db, userId).pairingToken)!.deviceId;
  b = pairDevice(db, createPairingToken(db, userId).pairingToken)!.deviceId;
});

describe("usage history", () => {
  it("adds up each counting day over every device, skipping none, and starts the day at the reset", () => {
    session(a, "tube", "2026-03-01T10:00:00", "2026-03-01T10:30:00");
    session(b, "tube", "2026-03-01T12:00:00", "2026-03-01T12:15:00");
    session(a, "game", "2026-03-04T02:00:00", "2026-03-04T02:20:00"); // Before the 04:00 reset: still the 3rd.
    const h = usageHistory(db, userId, at("2026-03-10T09:00:00"));
    expect(h.today).toBe("2026-03-10");
    expect(h.days.map((d) => d.day)).toEqual(["2026-03-01", "2026-03-02", "2026-03-03", "2026-03-04", "2026-03-05", "2026-03-06", "2026-03-07", "2026-03-08", "2026-03-09", "2026-03-10"]);
    expect(h.days[0].apps).toEqual({ tube: 45 * MIN });
    expect(h.days[2].apps).toEqual({ game: 20 * MIN });
    expect(h.days[3].apps).toEqual({});
  });

  it("shows at least a week, and cuts a session that runs past the reset", () => {
    session(a, "tube", "2026-03-10T03:50:00", "2026-03-10T04:10:00");
    const h = usageHistory(db, userId, at("2026-03-10T09:00:00"));
    expect(h.days).toHaveLength(7);
    expect(h.days.at(-2)!.apps).toEqual({ tube: 10 * MIN });
    expect(h.days.at(-1)!.apps).toEqual({ tube: 10 * MIN });
  });

  it("splits a day into hours from the reset, counting only the time the device counted", () => {
    session(a, "tube", "2026-03-10T05:50:00", "2026-03-10T06:10:00", 10 * MIN);
    const hours = usageHours(db, userId, "2026-03-10");
    expect(hours).toHaveLength(24);
    expect(hours[1]).toEqual({ tube: 5 * MIN });
    expect(hours[2]).toEqual({ tube: 5 * MIN });
    expect(hours[0]).toEqual({});
  });
});
