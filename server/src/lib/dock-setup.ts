// Setting up a tablet from the panel (spec: Provisioning > Setup flow). The panel asks the Server, the Server queues
// `setup_tablet` for the Dock that sees the tablet, and the Dock does the ADB work and acks.
import { and, eq, inArray, isNull, ne, sql } from "drizzle-orm";
import type { Db } from "@/db";
import { commands, devices, users } from "@/db/schema";
import type { components } from "@/generated/schema";
import { type Command } from "./commands";
import type { DeviceIcon } from "./device-icons";
import { canSetUp, type TabletNeed } from "./dock-need";
import { tabletCards } from "./dock-tablets";
import { createPairingToken } from "./pairing";
import { serverTarget } from "./server-addresses";
import { createUser } from "./policies";
import { isLive, requestSync } from "./live";
import { requestRemoval } from "./remove-device";

type CommandAck = components["schemas"]["CommandAck"];

/** A setup that is not acked by then is not worth running any more: the tablet may be gone from the dock. */
export const SETUP_EXPIRY_MS = 10 * 60 * 1000;
/** The pairing token inside the command lives this long: the setup plus the time the Guard needs to pair. */
const PAIRING_TTL_MS = 15 * 60 * 1000;

export interface SetupRequest {
  dockId: string;
  serial: string;
  /** An existing User, or `newUserName` to make one. */
  userId?: string;
  newUserName?: string;
  deviceName: string;
  deviceIcon?: DeviceIcon;
  /** The User's devices to remove once the new one is paired ("replace"). */
  replaceDeviceIds?: string[];
  serverUrl: string;
  apkUrl: string;
  apkSha256: string;
}

export type SetupError =
  | { error: "tablet_not_found" }
  | { error: "not_ready"; need: TabletNeed }
  | { error: "unknown_user" }
  | { error: "name_taken" }
  | { error: "user_required" }
  | { error: "bad_replace" }
  | { error: "dock_offline" };

/** Starts a setup. The new User (if asked for) is made only after every check has passed. */
export function startSetup(
  db: Db,
  req: SetupRequest,
  dispatch: (dockId: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }) => Command | null,
  dockOnline: boolean,
  now = Date.now(),
): { command: Command; userId: string } | SetupError {
  if (!dockOnline) return { error: "dock_offline" };
  const tablet = tabletCards(db, req.dockId).find((t) => t.serial === req.serial);
  if (!tablet) return { error: "tablet_not_found" };
  if (!canSetUp(tablet.need)) return { error: "not_ready", need: tablet.need };

  let userId = req.userId;
  if (userId) {
    if (!db.select().from(users).where(eq(users.id, userId)).get()) return { error: "unknown_user" };
  } else if (req.newUserName) {
    if (db.select().from(users).where(eq(users.name, req.newUserName)).get()) return { error: "name_taken" };
  } else return { error: "user_required" };

  const replace = [...new Set(req.replaceDeviceIds ?? [])];
  if (replace.length > 0) {
    // Only the chosen User's own devices, and only ones still showing.
    if (!userId) return { error: "bad_replace" };
    const own = new Set(db.select({ id: devices.id }).from(devices).where(and(eq(devices.userId, userId), isNull(devices.removedAt))).all().map((d) => d.id));
    if (replace.some((id) => !own.has(id))) return { error: "bad_replace" };
  }

  userId ??= createUser(db, req.newUserName!).id;
  const { pairingToken } = createPairingToken(db, userId, { deviceName: req.deviceName, deviceIcon: req.deviceIcon, serial: tablet.serial, ttlMs: PAIRING_TTL_MS, now });
  const params: components["schemas"]["SetupTabletParams"] & { userId: string; replaceDeviceIds?: string[] } = {
    serial: tablet.serial, ...serverTarget(db, req.serverUrl), apkUrl: req.apkUrl, apkSha256: req.apkSha256, pairingToken, deviceName: req.deviceName,
    userId, ...(replace.length > 0 && { replaceDeviceIds: replace }),
  };
  const command = dispatch(req.dockId, { type: "setup_tablet", params, expiresAt: now + SETUP_EXPIRY_MS });
  if (!command) return { error: "dock_offline" };
  return { command, userId };
}

type Dispatch = (dockId: string, input: { type: string; params: Record<string, unknown>; expiresAt: number }) => Command | null;

/** Queues `install_guard`: the Guard goes on the tablet and becomes Device Owner, without being paired. */
export function startInstall(
  db: Db,
  req: { dockId: string; serial: string; apkUrl: string; apkSha256: string },
  dispatch: Dispatch,
  dockOnline: boolean,
  now = Date.now(),
): { command: Command } | SetupError {
  if (!dockOnline) return { error: "dock_offline" };
  const tablet = tabletCards(db, req.dockId).find((t) => t.serial === req.serial);
  if (!tablet) return { error: "tablet_not_found" };
  if (!canSetUp(tablet.need)) return { error: "not_ready", need: tablet.need };
  const command = dispatch(req.dockId, { type: "install_guard", params: { serial: tablet.serial, apkUrl: req.apkUrl, apkSha256: req.apkSha256 }, expiresAt: now + SETUP_EXPIRY_MS });
  return command ? { command } : { error: "dock_offline" };
}

/**
 * Queues `pair_tablet`: a tablet that has the Guard as Device Owner is paired with a User, as a new device that carries
 * the tablet's serial. The Guard's old pairing, if it has one, is replaced. A tablet already linked to a device is refused.
 */
export function startPair(
  db: Db,
  req: { dockId: string; serial: string; userId: string; deviceName: string; deviceIcon?: DeviceIcon; serverUrl: string },
  dispatch: Dispatch,
  dockOnline: boolean,
  now = Date.now(),
): { command: Command } | SetupError | { error: "already_paired" } {
  if (!dockOnline) return { error: "dock_offline" };
  const tablet = tabletCards(db, req.dockId).find((t) => t.serial === req.serial);
  if (!tablet) return { error: "tablet_not_found" };
  if (tablet.need !== "set_up") return { error: "not_ready", need: tablet.need };
  if (tablet.known) return { error: "already_paired" };
  if (!db.select().from(users).where(eq(users.id, req.userId)).get()) return { error: "unknown_user" };
  const { pairingToken } = createPairingToken(db, req.userId, { deviceName: req.deviceName, deviceIcon: req.deviceIcon, serial: tablet.serial, ttlMs: PAIRING_TTL_MS, now });
  const command = dispatch(req.dockId, {
    type: "pair_tablet", params: { serial: tablet.serial, ...serverTarget(db, req.serverUrl), pairingToken, force: true, userId: req.userId }, expiresAt: now + SETUP_EXPIRY_MS,
  });
  return command ? { command } : { error: "dock_offline" };
}

/** Takes the plain tokens (and the family password) out of finished setup, pair, rotate and type commands, so they are not kept. Returns how many were cleaned. */
export function scrubSetupTokens(db: Db): number {
  const clean = (key: "pairingToken" | "deviceToken" | "password", types: string[]) => db.update(commands).set({ params: sql`json_remove(${commands.params}, ${"$." + key})` })
    .where(and(inArray(commands.type, types), ne(commands.status, "pending"), sql`json_extract(${commands.params}, ${"$." + key}) is not null`)).run().changes;
  return clean("pairingToken", ["setup_tablet", "pair_tablet"]) + clean("deviceToken", ["rotate_token"]) + clean("password", ["type_password"]);
}

/**
 * Called when a Dock's ack counted. A finished setup drops its pairing token and, when it asked to replace the User's
 * old devices, asks them to remove themselves now that the new one is paired. `removed` is told of each one asked, so a
 * docked one can have its Guard uninstalled.
 */
export function onDockAck(db: Db, _dockId: string, acked: (Command & { status: CommandAck["status"] }) | null, removed: (deviceId: string) => void = () => {}): void {
  if (!acked || (acked.type !== "setup_tablet" && acked.type !== "pair_tablet" && acked.type !== "rotate_token" && acked.type !== "type_password")) return;
  scrubSetupTokens(db);
  if (acked.type !== "setup_tablet" || acked.status !== "done") return;
  const ids = (acked.params as { replaceDeviceIds?: unknown } | undefined)?.replaceDeviceIds;
  if (!Array.isArray(ids)) return;
  for (const id of ids) {
    if (typeof id !== "string") continue;
    const online = isLive(id);
    if (!requestRemoval(db, id, online)) continue;
    if (online) requestSync(db, id);
    removed(id);
  }
}
