// Agent updates (spec: Architecture > Agent updates). The Server hosts one Guard APK and knows its version. Every minute it
// looks for devices that report an older one and pushes `update_guard` to those that are online. A docked tablet that
// the live update did not reach (offline, or it failed) is updated over ADB by its Dock instead, `update_guard_adb`.
import { and, desc, eq, isNull } from "drizzle-orm";
import type { Db } from "@/db";
import { commands, devices } from "@/db/schema";
import type { Command } from "./commands";
import { type GuardBuild, isOutdated } from "./guard-build";
import { dockedTablets } from "./panel";
import { SERVER_URL_KEY, isLoopback } from "./server-url";
import { getSetting } from "./settings";

/** The first Dock version that knows `update_guard_adb`. */
export const UPDATE_MIN_DOCK_VERSION = 35;

/** How long a pushed update may wait for a Guard that connects late. The sweep pushes again on the next connect. */
const LIVE_EXPIRY_MS = 30 * 60 * 1000;
const DOCK_EXPIRY_MS = 15 * 60 * 1000;
/** After a live attempt, the Dock waits this long before taking over: a working update is over in a minute or two. */
const FALLBACK_AFTER_MS = 10 * 60 * 1000;
/** The same command for the same version is not sent again within this time. */
const RETRY_MS = 60 * 60 * 1000;
/** After this many tries for one version a device is left alone (the flag stays), until a newer APK is deployed. */
const MAX_ATTEMPTS = 3;

type Dispatch = (id: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }) => Command | null;

export interface Tries {
  attempts: number;
  lastAt: number;
  pending: boolean;
}

/** What was already sent that [match]es: how many times, when last, and whether one still waits. */
export function tries(db: Db, where: ReturnType<typeof eq>, type: string, match: (params: { version?: number; serial?: string }) => boolean): Tries {
  const rows = db.select({ params: commands.params, issuedAt: commands.issuedAt, status: commands.status }).from(commands)
    .where(and(where, eq(commands.type, type))).orderBy(desc(commands.issuedAt)).limit(50).all()
    .filter((r) => { try { return match(JSON.parse(r.params ?? "{}")); } catch { return false; } });
  return { attempts: rows.length, lastAt: rows[0]?.issuedAt ?? 0, pending: rows.some((r) => r.status === "pending") };
}

export const wait = (t: Tries, now: number) => t.pending || t.attempts >= MAX_ATTEMPTS || now - t.lastAt < RETRY_MS;

export interface UpdateOptions {
  latest: GuardBuild;
  isLive: (deviceId: string) => boolean;
  dispatchDevice: Dispatch;
  dispatchDock: Dispatch;
  now?: number;
}

/**
 * Sends what each out-of-date device needs. Returns how many commands it sent: `live` to Guards, `adb` to Docks.
 * Safe to call every minute: a device with a command waiting, or one sent within the hour, is left alone.
 */
export function queueGuardUpdates(db: Db, o: UpdateOptions): { live: number; adb: number } {
  const now = o.now ?? Date.now();
  const serverUrl = getSetting(db, SERVER_URL_KEY);
  const docked = dockedTablets(db, now, UPDATE_MIN_DOCK_VERSION);
  const out = { live: 0, adb: 0 };
  for (const d of db.select().from(devices).where(isNull(devices.removedAt)).all()) {
    if (!isOutdated(d.version, o.latest) || d.removalRequestedAt !== null) continue;
    const live = tries(db, eq(commands.deviceId, d.id), "update_guard", (p) => p.version === o.latest.version);
    if (o.isLive(d.id) && !wait(live, now)) {
      const params = { version: o.latest.version, sha256: o.latest.sha256, bytes: o.latest.size };
      if (o.dispatchDevice(d.id, { type: "update_guard", params, expiresAt: now + LIVE_EXPIRY_MS })) out.live++;
      continue;
    }
    // Offline, or the live update did not work (an older Guard refuses the command): a Dock that has the tablet docked
    // installs the APK over ADB, once the live path has had its turn.
    const dockId = d.serial ? docked.get(d.serial) : undefined;
    if (!d.serial || !dockId || !serverUrl || isLoopback(serverUrl) || now - live.lastAt < FALLBACK_AFTER_MS) continue;
    const adb = tries(db, eq(commands.dockId, dockId), "update_guard_adb", (p) => p.serial === d.serial && p.version === o.latest.version);
    if (wait(adb, now)) continue;
    const params = { serial: d.serial, version: o.latest.version, apkUrl: `${serverUrl.replace(/\/+$/, "")}/v1/guard.apk`, apkSha256: o.latest.sha256 };
    if (o.dispatchDock(dockId, { type: "update_guard_adb", params, expiresAt: now + DOCK_EXPIRY_MS })) out.adb++;
  }
  return out;
}
