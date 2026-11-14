import { beforeEach, describe, expect, it } from "vitest";
import { eq } from "drizzle-orm";
import { openDb, type Db } from "@/db";
import { commands, devices, tokens } from "@/db/schema";
import { queueDockCommand } from "./commands";
import { authenticateDevice } from "./device-auth";
import { createDockCode, pairDock, reportDockStatus } from "./docks";
import { createPairingToken, pairDevice } from "./pairing";
import { createUser, ensureSharedPolicy } from "./policies";
import { dockedTablets } from "./panel";
import { SERVER_URL_KEY } from "./server-url";
import { setSetting } from "./settings";
import { CLAIM_AFTER_MS, CLAIM_EVERY_MS, claimDockedDevices, resetClaims, revokeStaleRotations, rotateTokensDue, ROTATE_MIN_DOCK_VERSION } from "./token-rotation";
import { scrubSetupTokens } from "./dock-setup";
import { recordDockAck } from "./commands";
import { setTimeZone } from "./zone-time";

let db: Db;
let dockId: string;
let deviceId: string;
let first: string;
const utc = (s: string) => Date.parse(`${s}Z`);
const req = (token: string) => new Request("http://x/v1/policy", { headers: { authorization: `Bearer ${token}` } });
const dispatch = (id: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }) => queueDockCommand(db, id, input);

beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
  setTimeZone(db, "UTC");
  setSetting(db, SERVER_URL_KEY, "http://192.168.1.10:3010");
  dockId = pairDock(db, createDockCode(db).code, { version: ROTATE_MIN_DOCK_VERSION, platform: "linux" })!.dockId;
  const userId = createUser(db, "Anna").id;
  const paired = pairDevice(db, createPairingToken(db, userId, { deviceName: "Tablet", serial: "T1" }).pairingToken)!;
  deviceId = paired.deviceId;
  first = paired.deviceToken;
  db.update(devices).set({ pairedAt: utc("2026-11-01T00:00:00") }).where(eq(devices.id, deviceId)).run(); // Paired long before the nights below.
});

const dock = (now: number, charging = true, version = ROTATE_MIN_DOCK_VERSION) =>
  reportDockStatus(db, dockId, { version, platform: "linux", tablets: [{ serial: "T1", adbSerial: "T1", state: "device", charging }] as never }, now);

describe("nightly rotation", () => {
  it("queues one rotation per night for a docked tablet, with the Server's address", () => {
    const now = utc("2026-11-12T03:30:00");
    dock(now);
    expect(rotateTokensDue(db, dispatch, now)).toBe(1);
    const cmd = db.select().from(commands).get()!;
    expect(cmd).toMatchObject({ type: "rotate_token", dockId, status: "pending" });
    expect(JSON.parse(cmd.params!)).toMatchObject({ serial: "T1", serverUrl: "http://192.168.1.10:3010" });
    expect(rotateTokensDue(db, dispatch, now + 3600_000)).toBe(0); // Done for tonight.
    dock(utc("2026-11-13T03:30:00"));
    expect(rotateTokensDue(db, dispatch, utc("2026-11-13T03:30:00"))).toBe(1); // Next night.
  });

  it("leaves a device alone that was paired after tonight's 03:00: its token is brand new", () => {
    const now = utc("2026-11-12T15:00:00");
    db.update(devices).set({ pairedAt: now - 60_000 }).where(eq(devices.id, deviceId)).run();
    dock(now);
    expect(rotateTokensDue(db, dispatch, now)).toBe(0);
    dock(utc("2026-11-13T03:30:00"));
    expect(rotateTokensDue(db, dispatch, utc("2026-11-13T03:30:00"))).toBe(1);
  });

  it("waits until the tablet is docked, even if that is late in the day", () => {
    expect(rotateTokensDue(db, dispatch, utc("2026-11-12T03:30:00"))).toBe(0); // No Dock saw it.
    dock(utc("2026-11-12T15:00:00"));
    expect(rotateTokensDue(db, dispatch, utc("2026-11-12T15:00:00"))).toBe(1);
  });

  it("does nothing before 03:00 for a device already done the night before", () => {
    dock(utc("2026-11-12T03:30:00"));
    rotateTokensDue(db, dispatch, utc("2026-11-12T03:30:00"));
    dock(utc("2026-11-13T01:00:00"));
    expect(rotateTokensDue(db, dispatch, utc("2026-11-13T01:00:00"))).toBe(0);
  });

  it("needs a Dock that knows the command, a charging tablet and a usable Server address", () => {
    const now = utc("2026-11-12T03:30:00");
    dock(now, true, ROTATE_MIN_DOCK_VERSION - 1);
    expect(rotateTokensDue(db, dispatch, now)).toBe(0);
    dock(now, false);
    expect(rotateTokensDue(db, dispatch, now)).toBe(0);
    dock(now);
    setSetting(db, SERVER_URL_KEY, "http://localhost:3010");
    expect(rotateTokensDue(db, dispatch, now)).toBe(0);
  });

  it("keeps the old token working until the new one is first used, then revokes it", () => {
    const now = utc("2026-11-12T03:30:00");
    dock(now);
    rotateTokensDue(db, dispatch, now);
    const next = JSON.parse(db.select().from(commands).get()!.params!).deviceToken as string;
    expect(authenticateDevice(db, req(first), now)?.deviceId).toBe(deviceId);
    expect(authenticateDevice(db, req(next), now)?.deviceId).toBe(deviceId);
    expect(authenticateDevice(db, req(first), now)).toBeNull(); // Revoked by the first use of the new one.
    expect(authenticateDevice(db, req(next), now)?.deviceId).toBe(deviceId);
  });

  it("drops a rotation token that was never used, and keeps the old one", () => {
    const now = utc("2026-11-12T03:30:00");
    dock(now);
    rotateTokensDue(db, dispatch, now);
    expect(revokeStaleRotations(db, now + 3600_000)).toBe(0);
    expect(revokeStaleRotations(db, now + 25 * 3600_000)).toBe(1);
    expect(authenticateDevice(db, req(first), now)?.deviceId).toBe(deviceId);
  });

  it("scrubs the plain token from a finished command", () => {
    const now = utc("2026-11-12T03:30:00");
    dock(now);
    rotateTokensDue(db, dispatch, now);
    const cmd = db.select().from(commands).get()!;
    expect(scrubSetupTokens(db)).toBe(0); // Still pending.
    recordDockAck(db, dockId, { commandId: cmd.id, status: "done", ackedAt: now });
    expect(scrubSetupTokens(db)).toBe(1);
    expect(JSON.parse(db.select().from(commands).get()!.params!)).not.toHaveProperty("deviceToken");
    expect(db.select().from(devices).where(eq(devices.id, deviceId)).get()!.tokenRotatedAt).toBe(now);
    expect(db.select().from(tokens).all().filter((t) => t.label === "rotation")).toHaveLength(1);
    expect(dockedTablets(db, now).size).toBe(1);
  });
});

describe("claiming a docked tablet", () => {
  const now = utc("2026-11-12T15:00:00");
  const seen = (ago: number | null) => db.update(devices).set({ lastSeenAt: ago === null ? null : now - ago }).where(eq(devices.id, deviceId)).run();
  const offline = () => false;
  beforeEach(() => resetClaims());

  it("hands a docked tablet that is not connected here this Server's address and a new token", () => {
    dock(now);
    seen(CLAIM_AFTER_MS + 1000);
    expect(claimDockedDevices(db, dispatch, offline, now)).toBe(1);
    const cmd = db.select().from(commands).get()!;
    expect(cmd).toMatchObject({ type: "rotate_token", dockId, status: "pending" });
    expect(JSON.parse(cmd.params!)).toMatchObject({ serial: "T1", serverUrl: "http://192.168.1.10:3010" });
    expect(db.select().from(tokens).all().filter((t) => t.label === "rotation")).toHaveLength(1);
  });

  it("leaves a tablet alone that is connected here, was just seen, or is not docked", () => {
    dock(now);
    seen(CLAIM_AFTER_MS + 1000);
    expect(claimDockedDevices(db, dispatch, () => true, now)).toBe(0);
    seen(5000); // A Guard that is only reconnecting.
    expect(claimDockedDevices(db, dispatch, offline, now)).toBe(0);
    seen(CLAIM_AFTER_MS + 1000);
    dock(now, false); // Not charging: not docked.
    expect(claimDockedDevices(db, dispatch, offline, now)).toBe(0);
  });

  it("claims a tablet this Server has never heard from", () => {
    dock(now);
    seen(null);
    expect(claimDockedDevices(db, dispatch, offline, now)).toBe(1);
  });

  it("tries again only after a while, and not at all without a usable Server address", () => {
    dock(now);
    seen(60 * 60_000);
    expect(claimDockedDevices(db, dispatch, offline, now)).toBe(1);
    expect(claimDockedDevices(db, dispatch, offline, now + CLAIM_EVERY_MS - 1000)).toBe(0);
    dock(now + CLAIM_EVERY_MS + 1000);
    expect(claimDockedDevices(db, dispatch, offline, now + CLAIM_EVERY_MS + 1000)).toBe(1);
    resetClaims();
    setSetting(db, SERVER_URL_KEY, "http://localhost:3010");
    expect(claimDockedDevices(db, dispatch, offline, now + 2 * CLAIM_EVERY_MS)).toBe(0);
  });

  it("leaves a device whose removal is pending", () => {
    dock(now);
    seen(60 * 60_000);
    db.update(devices).set({ removalRequestedAt: now }).where(eq(devices.id, deviceId)).run();
    expect(claimDockedDevices(db, dispatch, offline, now)).toBe(0);
  });
});
