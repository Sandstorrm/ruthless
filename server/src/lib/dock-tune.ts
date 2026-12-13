// A device paired without a Dock (the Guard app or the setup wizard) lacks what only ADB can grant: usage access, screenshots and
// the battery exemption. Its Guard says so in its heartbeat, with its hardware serial; when a Dock sees that serial, the Server has
// the Dock grant them (schema/RULES.md).
import { and, eq, isNull, ne } from "drizzle-orm";
import type { Db } from "@/db";
import { devices, dockTablets } from "@/db/schema";
import type { components } from "@/generated/schema";
import type { DockDispatch } from "./docks";

export type Grant = NonNullable<components["schemas"]["Heartbeat"]["missing"]>[number];

/** A device is sent to be tuned this seldom, so one that will not take a grant is not asked at every report. */
export const TUNE_EVERY_MS = 30 * 60 * 1000;
const TUNE_EXPIRY_MS = 5 * 60 * 1000;

// On globalThis: the heartbeat and Dock status routes are bundled apart. After a restart the next heartbeat fills it again.
const g = globalThis as unknown as { __ruthlessTune?: { missing: Map<string, Grant[]>; asked: Map<string, number> } };
const state = () => (g.__ruthlessTune ??= { missing: new Map(), asked: new Map() });

/** What a device said it lacks that only a Dock can grant, for the panel to say so. Empty until it has said, which it does within a heartbeat. */
export const missingFor = (deviceId: string): Grant[] => state().missing.get(deviceId) ?? [];

/** Takes what a heartbeat says about the Guard's own setup. True when the device's serial is new, so panels should read it again. */
export function noteGuardSetup(db: Db, deviceId: string, hb: Pick<components["schemas"]["Heartbeat"], "serial" | "missing">): boolean {
  if (hb.missing) state().missing.set(deviceId, hb.missing);
  if (!hb.serial) return false;
  const serial = hb.serial;
  if (db.select({ serial: devices.serial }).from(devices).where(eq(devices.id, deviceId)).get()?.serial === serial) return false;
  db.transaction((tx) => {
    // The same hardware paired before: that entry must not be matched to it, or be handed a token over ADB.
    tx.update(devices).set({ serial: null }).where(and(eq(devices.serial, serial), ne(devices.id, deviceId))).run();
    tx.update(devices).set({ serial }).where(eq(devices.id, deviceId)).run();
  });
  return true;
}

/** Queues `tune_guard` for each device this Dock sees whose Guard lacks something. Returns how many. */
export function tuneSeenDevices(db: Db, dockId: string, dispatch: DockDispatch, now = Date.now()): number {
  const { missing, asked } = state();
  const seen = db.select({ serial: dockTablets.serial }).from(dockTablets).where(and(eq(dockTablets.dockId, dockId), eq(dockTablets.state, "device"))).all();
  let queued = 0;
  for (const { serial } of seen) {
    const d = db.select({ id: devices.id, removal: devices.removalRequestedAt }).from(devices).where(and(eq(devices.serial, serial), isNull(devices.removedAt))).get();
    if (!d || d.removal !== null || !missing.get(d.id)?.length || now - (asked.get(d.id) ?? -Infinity) < TUNE_EVERY_MS) continue;
    if (!dispatch(dockId, { type: "tune_guard", params: { serial }, expiresAt: now + TUNE_EXPIRY_MS })) continue;
    asked.set(d.id, now);
    queued++;
  }
  return queued;
}

/** Forgets what Guards said and when they were asked about (tests). */
export const resetTuning = () => { g.__ruthlessTune = undefined; };
