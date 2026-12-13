// Data and the login check for the Admin panel pages. The pages read the database directly; the panel's
// buttons use the same /api/admin endpoints as the Admin app.
import { and, eq, isNull } from "drizzle-orm";
import { cookies } from "next/headers";
import { redirect } from "next/navigation";
import { getDb, type Db } from "@/db";
import { devices, dockTablets, docks, users } from "@/db/schema";
import type { DeviceIcon } from "./device-icons";
import { isSetUp, SESSION_COOKIE, validSession } from "./admin-auth";
import { missingFor, type Grant } from "./dock-tune";
import { getHeartbeatMs, onlineWithinMs } from "./heartbeat";
import { isDockLive } from "./dock-live";
import { tabletCards, type TabletCard } from "./dock-tablets";
import { cachedGuard, isOutdated } from "./guard-build";
import { isLive } from "./live";
import { forgetExpiredDockRemovals } from "./dock-removal";
import { forgetExpiredRemovals } from "./remove-device";
import { countFlagsByUser, listLogs } from "./logs";
import { parsePrefs, PREFS_COOKIE, type Prefs } from "./prefs";
import { timeoutOf, type TimeoutState } from "./timeouts";

/** Sends the visitor to setup or login when they cannot see the panel. Call it at the top of every panel page. */
export async function requirePanel(): Promise<Db> {
  const db = getDb();
  if (!isSetUp(db)) redirect("/setup");
  if (!validSession(db, (await cookies()).get(SESSION_COOKIE)?.value)) redirect("/login");
  return db;
}

/** The panel display preferences from this browser's cookie. */
export async function readPrefs(): Promise<Prefs> {
  return parsePrefs((await cookies()).get(PREFS_COOKIE)?.value);
}


export interface DeviceCard {
  id: string;
  /** The User it belongs to. */
  userId: string;
  name: string;
  pairedAt: number;
  icon: DeviceIcon;
  version: number | null;
  osVersion: string | null;
  features: string[];
  lastSeenAt: number | null;
  online: boolean;
  /** When the admin asked for the device to be removed, while it has not yet complied. */
  removalRequestedAt: number | null;
  batteryPercent?: number;
  charging?: boolean;
  /** The docking rule applies to this device (false: the admin exempted it, for a phone or a device that is travelling). */
  dockingEnabled: boolean;
  /** Plugged into a Dock that is online and charging (spec: Docking). Needs the device to have been set up or paired by a Dock. */
  docked: boolean;
  /** What the device still lacks that only a Dock can grant (`Heartbeat.missing`): it was set up or paired without one. */
  needsDock: Grant[];
  /** What a person has to do on the device, when an online Dock that sees it says so (`DockNotice`). */
  notice: string | null;
  /** The timeout that is on for it, if any (`lib/timeouts.ts`). */
  timeout: TimeoutState | null;
  /** The Guard on it is older than the APK the Server hosts. `latestVersion` is that APK's version. */
  outdated: boolean;
  latestVersion: number | null;
}

export interface UserCard {
  id: string;
  name: string;
  devices: DeviceCard[];
  tamperFlags: number;
}

/** The Docks that count as online (live socket, or seen within the heartbeat window). */
export function onlineDockIds(db: Db, now = Date.now()): Set<string> {
  const within = onlineWithinMs(getHeartbeatMs(db));
  return new Set(db.select({ id: docks.id, seen: docks.lastSeenAt }).from(docks).where(isNull(docks.revokedAt)).all()
    .filter((d) => isDockLive(d.id) || (d.seen !== null && now - d.seen < within)).map((d) => d.id));
}

/**
 * The tablets that an online Dock sees, answering over ADB, and that are charging: serial to the Dock that sees it.
 */
export function dockedTablets(db: Db, now = Date.now()): Map<string, string> {
  const online = onlineDockIds(db, now);
  return new Map(db.select().from(dockTablets).all().filter((t) => online.has(t.dockId) && t.state === "device" && t.charging === true).map((t) => [t.serial, t.dockId]));
}

/** What online Docks say a person has to do, by serial. */
function dockNotices(db: Db, now: number): Map<string, string> {
  const online = onlineDockIds(db, now);
  return new Map(db.select({ serial: dockTablets.serial, dockId: dockTablets.dockId, notice: dockTablets.notice }).from(dockTablets).all()
    .flatMap((t) => (t.notice !== null && online.has(t.dockId) ? [[t.serial, t.notice] as const] : [])));
}

/** The serials of the docked tablets. */
export function dockedSerials(db: Db, now = Date.now()): Set<string> {
  return new Set(dockedTablets(db, now).keys());
}

export function deviceCards(db: Db, userId?: string, now = Date.now()): DeviceCard[] {
  forgetExpiredRemovals(db, now); // Also swept hourly; doing it here means the panel never shows one that is overdue.
  const docked = dockedSerials(db, now);
  const notices = dockNotices(db, now);
  const latest = cachedGuard();
  const active = isNull(devices.removedAt);
  const rows = userId ? db.select().from(devices).where(and(eq(devices.userId, userId), active)).all() : db.select().from(devices).where(active).all();
  return rows.map((d) => {
    // Older Guards logged heartbeats; until a device sends the new kind, fall back to its last logged one.
    const beat = d.batteryPercent === null ? listLogs(db, { deviceId: d.id, type: "heartbeat", limit: 1 })[0]?.data : undefined;
    return {
      id: d.id, userId: d.userId, name: d.name, pairedAt: d.pairedAt, icon: d.icon, version: d.version, osVersion: d.osVersion, features: JSON.parse(d.features) as string[],
      lastSeenAt: d.lastSeenAt, removalRequestedAt: d.removalRequestedAt, online: isLive(d.id),
      batteryPercent: d.batteryPercent ?? (typeof beat?.batteryPercent === "number" ? beat.batteryPercent : undefined),
      charging: d.charging ?? (typeof beat?.charging === "boolean" ? beat.charging : undefined),
      dockingEnabled: d.dockingEnabled,
      docked: d.serial !== null && docked.has(d.serial),
      needsDock: missingFor(d.id),
      notice: (d.serial !== null && notices.get(d.serial)) || null,
      timeout: timeoutOf(d, now),
      outdated: isOutdated(d.version, latest), latestVersion: latest?.version ?? null,
    };
  });
}

export function userCards(db: Db, now = Date.now()): UserCard[] {
  const flagsByUser = countFlagsByUser(db);
  return db.select().from(users).orderBy(users.name).all().map((u) => ({
    id: u.id, name: u.name, devices: deviceCards(db, u.id, now), tamperFlags: flagsByUser.get(u.id) ?? 0,
  }));
}

export { ago } from "./ago";

export interface DockCard {
  id: string;
  name: string;
  platform: string | null;
  hostname: string | null;
  /** The repo version it reports; null before its first report. */
  version: number | null;
  adbVersion: string | null;
  adbSource: string | null;
  pairedAt: number;
  lastSeenAt: number | null;
  online: boolean;
  /** When the admin asked the Dock to uninstall itself; it is forgotten once it says it is doing so, or after 24 hours. */
  removalRequestedAt: number | null;
  /** The Dock is new enough to update and remove itself from the panel (version 65 or newer). */
  tablets: TabletCard[];
}

/** A Dock counts as online while its live socket is open, and otherwise for as long as a device would: the heartbeat timer of Settings. */
export function dockCards(db: Db, now = Date.now()): DockCard[] {
  forgetExpiredDockRemovals(db, now); // Also swept hourly, like the devices'.
  const within = onlineWithinMs(getHeartbeatMs(db));
  return db.select().from(docks).where(isNull(docks.revokedAt)).orderBy(docks.pairedAt).all().map((d) => ({
    id: d.id, name: d.name, platform: d.platform, hostname: d.hostname, version: d.version, adbVersion: d.adbVersion, adbSource: d.adbSource,
    pairedAt: d.pairedAt, lastSeenAt: d.lastSeenAt, removalRequestedAt: d.removalRequestedAt,
    online: isDockLive(d.id) || (d.lastSeenAt !== null && now - d.lastSeenAt < within),
    tablets: tabletCards(db, d.id),
  }));
}
