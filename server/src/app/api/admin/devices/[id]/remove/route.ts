import { getDb } from "@/db";
import { json, notFound, requireAdmin } from "@/lib/http";
import { isLive, requestSync } from "@/lib/live";
import { dispatchDockCommand } from "@/lib/dock-live";
import { startUninstall } from "@/lib/dock-uninstall";
import { requestRemoval } from "@/lib/remove-device";

export const dynamic = "force-dynamic";

/**
 * Asks a device to remove its Guard. Online, it hears at once and runs the removal. Offline, the request waits 24 hours
 * for it to reconnect; after that the server forgets the device. Either way the request is logged.
 */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  const online = isLive(id);
  if (!requestRemoval(db, id, online)) return notFound();
  // A docked tablet has its Guard uninstalled over ADB, with no prompt, once the Guard has given up Device Owner.
  const uninstall = startUninstall(db, id, (dockId, input) => dispatchDockCommand(db, dockId, input));
  if (online) requestSync(db, id);
  return json({ online, dockUninstall: uninstall !== null }, 202);
}
