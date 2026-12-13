import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { devices } from "@/db/schema";
import { eq } from "drizzle-orm";
import { listLogs } from "./logs";
import { createPairingToken, pairDevice } from "./pairing";
import { buildBundle, createUser, ensureSharedPolicy, getSharedPolicy, setSharedPolicy, setUserPolicy } from "./policies";
import { deviceTimeout, dismissTimeout, endTimeout, extendTimeout, startTimeout } from "./timeouts";

let db: Db;
let userId: string;
const NOW = 1_000_000;
const MIN = 60_000;

beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  userId = createUser(db, "Sam").id;
});

/** Pairs a device for the User, one whose Guard can do a timeout unless [features] says otherwise. */
function device(features = ["timeout"], user = userId) {
  const { pairingToken } = createPairingToken(db, user);
  const { deviceId } = pairDevice(db, pairingToken)!;
  db.update(devices).set({ features: JSON.stringify(features) }).where(eq(devices.id, deviceId)).run();
  return deviceId;
}
const version = () => buildBundle(db, userId)!.bundleVersion;

describe("starting a timeout", () => {
  it("locks every device of the User that can, at once and for the minutes given, and tells them to pull", () => {
    const a = device();
    const b = device();
    const old = device([]);
    const elsewhere = device(["timeout"], createUser(db, "Kim").id);
    const before = version();
    const result = startTimeout(db, { userId }, 30, NOW);
    expect(result.done.map((d) => d.id).sort()).toEqual([a, b].sort());
    expect(result.unable.map((d) => d.id)).toEqual([old]);
    expect(deviceTimeout(db, a, NOW)).toMatchObject({ startsAt: NOW, endsAt: NOW + 30 * MIN });
    expect(deviceTimeout(db, old, NOW)).toBeNull();
    expect(deviceTimeout(db, elsewhere, NOW)).toBeNull();
    expect(version()).toBeGreaterThan(before);
    expect(listLogs(db, { deviceId: a, type: "timeout_started", limit: 1 })[0].data).toEqual({ minutes: 30 });
  });

  it("has no end without minutes, and is over once a timed one runs out", () => {
    const a = device();
    startTimeout(db, { deviceId: a }, null, NOW);
    expect(deviceTimeout(db, a, NOW + 1000 * MIN)).toMatchObject({ endsAt: null });
    startTimeout(db, { deviceId: a }, 5, NOW);
    expect(deviceTimeout(db, a, NOW + 5 * MIN - 1)).not.toBeNull();
    expect(deviceTimeout(db, a, NOW + 5 * MIN)).toBeNull();
  });

  it("warns first for as long as the User's policy says, and counts the minutes from the lock", () => {
    const a = device();
    setSharedPolicy(db, { ...getSharedPolicy(db), version: undefined, timeout: { warnMinutes: 5 } } as never);
    startTimeout(db, { userId }, 10, NOW);
    expect(deviceTimeout(db, a, NOW)).toMatchObject({ startsAt: NOW + 5 * MIN, endsAt: NOW + 15 * MIN });
    setUserPolicy(db, userId, { timeout: { warnMinutes: 0 } });
    endTimeout(db, { userId }, NOW);
    startTimeout(db, { userId }, 10, NOW);
    expect(deviceTimeout(db, a, NOW)).toMatchObject({ startsAt: NOW, endsAt: NOW + 10 * MIN });
  });

  it("does not let a locked device go to warn it again", () => {
    const a = device();
    startTimeout(db, { deviceId: a }, null, NOW);
    setSharedPolicy(db, { ...getSharedPolicy(db), version: undefined, timeout: { warnMinutes: 5 } } as never);
    startTimeout(db, { deviceId: a }, 10, NOW + MIN);
    expect(deviceTimeout(db, a, NOW + MIN)).toMatchObject({ startsAt: NOW + MIN, endsAt: NOW + 11 * MIN });
  });
});

describe("a running timeout", () => {
  it("can be made longer when it has an end, and only then", () => {
    const timed = device();
    const open = device();
    startTimeout(db, { deviceId: timed }, 10, NOW);
    startTimeout(db, { deviceId: open }, null, NOW);
    const id = deviceTimeout(db, timed, NOW)!.id;
    expect(extendTimeout(db, { userId }, 5, NOW).done.map((d) => d.id)).toEqual([timed]);
    expect(deviceTimeout(db, timed, NOW)).toEqual({ id, startsAt: NOW, endsAt: NOW + 15 * MIN });
    expect(deviceTimeout(db, open, NOW)).toMatchObject({ endsAt: null });
  });

  it("is ended by an admin", () => {
    const a = device();
    startTimeout(db, { userId }, null, NOW);
    const before = version();
    expect(endTimeout(db, { userId }, NOW).done.map((d) => d.id)).toEqual([a]);
    expect(deviceTimeout(db, a, NOW)).toBeNull();
    expect(version()).toBeGreaterThan(before);
    expect(listLogs(db, { deviceId: a, type: "timeout_ended", limit: 1 })[0].data).toEqual({ by: "admin" });
    expect(endTimeout(db, { userId }, NOW).done).toEqual([]);
  });

  it("is ended by the device's PIN, but not one started since", () => {
    const a = device();
    startTimeout(db, { deviceId: a }, null, NOW);
    const first = deviceTimeout(db, a, NOW)!.id;
    startTimeout(db, { deviceId: a }, null, NOW);
    expect(dismissTimeout(db, a, first)).toBe(false);
    expect(dismissTimeout(db, a, deviceTimeout(db, a, NOW)!.id)).toBe(true);
    expect(deviceTimeout(db, a, NOW)).toBeNull();
  });
});
