// Removing a Dock (spec: Components > Dock > Removal). Like removing a device: the panel asks, the Dock removes itself and says
// so, and only then does the Server forget it. A Dock that is offline is given 24 hours to come back for it.
import { and, eq, isNotNull, isNull, lte } from "drizzle-orm";
import type { Db } from "@/db";
import { docks } from "@/db/schema";
import type { components } from "@/generated/schema";
import type { Command } from "./commands";
import { type DockDispatch, DOCK_SELF_MIN_VERSION, revokeDock } from "./docks";

type CommandAck = components["schemas"]["CommandAck"];

/** How long an offline Dock is given to reconnect and remove itself before the Server forgets it. */
export const DOCK_REMOVAL_GRACE_MS = 24 * 60 * 60 * 1000;

export type DockRemovalError = { error: "unknown_dock" | "too_old" | "already_requested" };

/**
 * The admin asked for this Dock to uninstall itself. Marks it as being removed and queues `uninstall_dock`, which waits for
 * the Dock if it is offline. A Dock too old to know the command has to be revoked instead (it stays installed on its computer).
 */
export function startDockRemoval(db: Db, dockId: string, dispatch: DockDispatch, now = Date.now()): { command: Command } | DockRemovalError {
  const d = db.select().from(docks).where(eq(docks.id, dockId)).get();
  if (!d || d.revokedAt !== null) return { error: "unknown_dock" };
  if (d.removalRequestedAt !== null) return { error: "already_requested" };
  if (d.version === null || d.version < DOCK_SELF_MIN_VERSION) return { error: "too_old" };
  const command = dispatch(dockId, { type: "uninstall_dock", params: {}, expiresAt: now + DOCK_REMOVAL_GRACE_MS });
  if (!command) return { error: "unknown_dock" };
  db.update(docks).set({ removalRequestedAt: now }).where(eq(docks.id, dockId)).run();
  return { command };
}

/**
 * The Dock's answer to `uninstall_dock`. `done` means it is removing itself now, so it is forgotten; anything else means it
 * stays, and the request is cancelled so the panel shows it as a normal Dock again. Returns true when the Dock was forgotten.
 */
export function onUninstallDockAck(db: Db, dockId: string, acked: (Command & { status: CommandAck["status"] }) | null, now = Date.now()): boolean {
  if (acked?.type !== "uninstall_dock") return false;
  if (acked.status === "done") return revokeDock(db, dockId, now);
  db.update(docks).set({ removalRequestedAt: null }).where(eq(docks.id, dockId)).run();
  return false;
}

/** Forgets Docks that were asked to remove themselves and never came back in time. Returns their ids. */
export function forgetExpiredDockRemovals(db: Db, now = Date.now()): string[] {
  const due = db.select({ id: docks.id }).from(docks)
    .where(and(isNull(docks.revokedAt), isNotNull(docks.removalRequestedAt), lte(docks.removalRequestedAt, now - DOCK_REMOVAL_GRACE_MS))).all().map((r) => r.id);
  for (const id of due) revokeDock(db, id, now);
  return due;
}
