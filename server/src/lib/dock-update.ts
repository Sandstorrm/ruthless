// Dock updates (spec: Components > Dock > Updates). The Server hosts one Dock bundle and knows its version. Every minute it
// looks for online Docks that report an older one and sends `update_guard`'s sibling, `update_dock`; the panel's Update
// button sends the same command at once. A Dock that is not a service cannot restart itself and answers `failed`.
import { and, eq, isNull } from "drizzle-orm";
import type { Db } from "@/db";
import { commands, docks } from "@/db/schema";
import type { Command } from "./commands";
import { dockBundleInfo } from "./dock-files";
import { type DockDispatch, DOCK_SELF_MIN_VERSION } from "./docks";
import { tries, wait } from "./guard-update";

/** An update the Dock did not pick up in this time is not worth running any more. */
const EXPIRY_MS = 15 * 60 * 1000;

export interface DockBuild {
  version: number;
  sha256: string;
}

export interface DockUpdateOptions {
  latest: DockBuild;
  isLive: (dockId: string) => boolean;
  dispatch: DockDispatch;
  now?: number;
}

/** The bundle the Server hosts: its checksum, and the repo version it was built from (the Server's own, since one build makes both). Null when there is no bundle. */
export async function latestDock(): Promise<DockBuild | null> {
  const info = await dockBundleInfo();
  const version = Number(process.env.RUTHLESS_VERSION);
  return info && Number.isInteger(version) && version > 0 ? { version, sha256: info.sha256 } : null;
}

const paramsFor = (latest: DockBuild) => ({ version: latest.version, sha256: latest.sha256 });

/**
 * Sends `update_dock` to every online Dock that is behind. Returns how many it sent. Safe to call every minute: a Dock with
 * the command waiting, one sent within the hour, or one that has had three tries for this version is left alone.
 */
export function queueDockUpdates(db: Db, o: DockUpdateOptions): number {
  const now = o.now ?? Date.now();
  let sent = 0;
  for (const d of db.select().from(docks).where(and(isNull(docks.revokedAt), isNull(docks.removalRequestedAt))).all()) {
    if (d.version === null || d.version < DOCK_SELF_MIN_VERSION || d.version >= o.latest.version || !o.isLive(d.id)) continue;
    if (wait(tries(db, eq(commands.dockId, d.id), "update_dock", (p) => p.version === o.latest.version), now)) continue;
    if (o.dispatch(d.id, { type: "update_dock", params: paramsFor(o.latest), expiresAt: now + EXPIRY_MS })) sent++;
  }
  return sent;
}

export type DockUpdateError = { error: "unknown_dock" | "too_old" | "up_to_date" | "offline" | "removing" };

/** The panel's Update button: sends the command now, whatever the limits of the sweep. */
export function startDockUpdate(db: Db, dockId: string, o: DockUpdateOptions): { command: Command } | DockUpdateError {
  const now = o.now ?? Date.now();
  const d = db.select().from(docks).where(eq(docks.id, dockId)).get();
  if (!d || d.revokedAt !== null) return { error: "unknown_dock" };
  if (d.removalRequestedAt !== null) return { error: "removing" };
  if (d.version === null || d.version < DOCK_SELF_MIN_VERSION) return { error: "too_old" };
  if (d.version >= o.latest.version) return { error: "up_to_date" };
  if (!o.isLive(dockId)) return { error: "offline" };
  const command = o.dispatch(dockId, { type: "update_dock", params: paramsFor(o.latest), expiresAt: now + EXPIRY_MS });
  return command ? { command } : { error: "unknown_dock" };
}
