import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";
import { othersUsage, storeTimers, userTimers } from "./timers";
import { unregisterDevice } from "./unregister";
import { commandInput, sharedPolicyInput, timersReportInput } from "./validate";

let db: Db;
let ada: string;
let tablet: string;
let phone: string;
let other: string;

const pair = (userId: string) => pairDevice(db, createPairingToken(db, userId).pairingToken)!.deviceId;
const min = 60_000;

beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  ada = createUser(db, "Ada").id;
  tablet = pair(ada);
  phone = pair(ada);
  other = pair(createUser(db, "Ben").id);
});

describe("shared daily limits", () => {
  it("answers with what the User's other devices used on the same day", () => {
    storeTimers(db, phone, { day: "2026-11-12", usageMs: { yt: 20 * min, maps: 5 * min }, grants: [] });
    storeTimers(db, other, { day: "2026-11-12", usageMs: { yt: 99 * min }, grants: [] });
    expect(othersUsage(db, tablet, ada, "2026-11-12")).toEqual({ day: "2026-11-12", othersMs: { yt: 20 * min, maps: 5 * min } });
  });

  it("does not count the asking device, other days, or removed devices", () => {
    storeTimers(db, tablet, { day: "2026-11-12", usageMs: { yt: 10 * min }, grants: [] });
    storeTimers(db, phone, { day: "2026-11-11", usageMs: { yt: 30 * min }, grants: [] });
    expect(othersUsage(db, tablet, ada, "2026-11-12").othersMs).toEqual({});
    storeTimers(db, phone, { day: "2026-11-12", usageMs: { yt: 30 * min }, grants: [] });
    unregisterDevice(db, phone);
    expect(othersUsage(db, tablet, ada, "2026-11-12").othersMs).toEqual({});
  });

  it("adds up several other devices", () => {
    const third = pair(ada);
    storeTimers(db, phone, { day: "d", usageMs: { yt: 1000 }, grants: [] });
    storeTimers(db, third, { day: "d", usageMs: { yt: 2000, tt: 500 }, grants: [] });
    expect(othersUsage(db, tablet, ada, "d").othersMs).toEqual({ yt: 3000, tt: 500 });
  });

  it("a new report replaces the old one", () => {
    storeTimers(db, phone, { day: "d", usageMs: { yt: 1000 }, grants: [] });
    storeTimers(db, phone, { day: "d", usageMs: { yt: 4000 }, grants: [] });
    expect(othersUsage(db, tablet, ada, "d").othersMs).toEqual({ yt: 4000 });
  });
});

describe("userTimers", () => {
  it("totals the newest day and lists running grants only", () => {
    storeTimers(db, tablet, { day: "2026-11-12", usageMs: { yt: 10 * min }, grants: [{ app: "yt", endsAt: 5000 }, { app: "tt", endsAt: 500 }] }, 100);
    storeTimers(db, phone, { day: "2026-11-12", usageMs: { yt: 5 * min }, grants: [] }, 100);
    const t = userTimers(db, ada, 1000);
    expect(t.day).toBe("2026-11-12");
    expect(t.usageMs).toEqual({ yt: 15 * min });
    expect(t.devices.find((d) => d.deviceId === tablet)!.grants).toEqual([{ app: "yt", endsAt: 5000 }]);
  });

  it("leaves out a device still on yesterday's count from the total", () => {
    storeTimers(db, tablet, { day: "2026-11-12", usageMs: { yt: 1000 }, grants: [] });
    storeTimers(db, phone, { day: "2026-11-11", usageMs: { yt: 9000 }, grants: [] });
    expect(userTimers(db, ada).usageMs).toEqual({ yt: 1000 });
  });

  it("is empty for a User with nothing reported", () => {
    expect(userTimers(db, ada)).toEqual({ day: null, usageMs: {}, grantedMs: {}, devices: [] });
  });
});

describe("validation", () => {
  it("accepts a timers report and rejects a bad day or negative time", () => {
    expect(timersReportInput.safeParse({ day: "2026-11-12", usageMs: { yt: 1 }, grants: [{ app: "yt", endsAt: 1 }] }).success).toBe(true);
    expect(timersReportInput.safeParse({ day: "today", usageMs: {}, grants: [] }).success).toBe(false);
    expect(timersReportInput.safeParse({ day: "2026-11-12", usageMs: { yt: -1 }, grants: [] }).success).toBe(false);
  });

  it("checks the params of daily_limit, schedule and volume_cap rules but keeps other types as they are", () => {
    const rules = (r: unknown) => sharedPolicyInput.safeParse({ rules: [r] }).success;
    expect(rules({ id: "a", type: "daily_limit", params: { app: "yt", minutes: 30 } })).toBe(true);
    expect(rules({ id: "a", type: "daily_limit", params: { app: "yt" } })).toBe(false);
    expect(rules({ id: "a", type: "schedule", params: { app: "yt", days: [1, 2], from: "15:00", to: "18:00", mode: "block" } })).toBe(true);
    expect(rules({ id: "a", type: "schedule", params: { app: "yt", days: [8], from: "15:00", to: "18:00" } })).toBe(false);
    expect(rules({ id: "a", type: "schedule", params: { app: "yt", days: [1], from: "25:00", to: "18:00" } })).toBe(false);
    expect(rules({ id: "a", type: "schedule", params: { app: "yt", days: [1], from: "15:00", to: "18:00", mode: "maybe" } })).toBe(false);
    expect(rules({ id: "a", type: "volume_cap", params: { maxPercent: 60, headphoneMaxPercent: 40 } })).toBe(true);
    expect(rules({ id: "a", type: "volume_cap", params: { maxPercent: 101 } })).toBe(false);
    expect(rules({ id: "a", type: "volume_cap", params: { headphoneMaxPercent: 40 } })).toBe(false);
    expect(rules({ id: "a", type: "docking", params: { deadline: "21:00", penalty: { type: "restricted_day" } } })).toBe(true);
    expect(rules({ id: "a", type: "docking", params: { deadline: "21:00", durationMinutes: 30, penalty: { type: "subtract_time", params: { minutes: 20 } } } })).toBe(true);
    expect(rules({ id: "a", type: "docking", params: { deadline: "late", penalty: { type: "restricted_day" } } })).toBe(false);
    expect(rules({ id: "a", type: "docking", params: { deadline: "21:00", penalty: { type: "subtract_time" } } })).toBe(false);
    expect(rules({ id: "a", type: "docking", params: { deadline: "21:00" } })).toBe(false);
    expect(rules({ id: "a", type: "future_rule", params: { whatever: true } })).toBe(true); // Unknown types are kept.
  });

  it("requires an app and minutes on grant commands", () => {
    expect(commandInput.safeParse({ type: "grant_app", params: { app: "yt", minutes: 15 } }).success).toBe(true);
    expect(commandInput.safeParse({ type: "grant_app", params: { app: "yt" } }).success).toBe(false);
    expect(commandInput.safeParse({ type: "grant_app", params: { app: "yt", minutes: 0 } }).success).toBe(false);
    expect(commandInput.safeParse({ type: "extend_grant", params: { app: "yt", minutes: 5 } }).success).toBe(true);
    expect(commandInput.safeParse({ type: "revoke_grant", params: { app: "yt" } }).success).toBe(true);
    expect(commandInput.safeParse({ type: "revoke_grant" }).success).toBe(false);
    expect(commandInput.safeParse({ type: "sync_policy" }).success).toBe(true);
  });

  it("adds up the part used under a grant, and accepts an older report without it", () => {
    storeTimers(db, tablet, { day: "d", usageMs: { yt: 120_000 }, grantedMs: { yt: 60_000 }, grants: [] });
    storeTimers(db, phone, { day: "d", usageMs: { yt: 30_000 }, grants: [] });
    const t = userTimers(db, ada);
    expect(t.usageMs).toEqual({ yt: 150_000 });
    expect(t.grantedMs).toEqual({ yt: 60_000 });
    expect(timersReportInput.safeParse({ day: "2026-11-12", usageMs: {}, grantedMs: { yt: 5 }, grants: [] }).success).toBe(true);
  });
});
