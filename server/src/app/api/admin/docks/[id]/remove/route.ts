import { getDb } from "@/db";
import { dispatchDockCommand, isDockLive } from "@/lib/dock-live";
import { startDockRemoval } from "@/lib/dock-removal";
import { json, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

/**
 * Asks a Dock to uninstall itself from the computer it runs on. Online, it hears at once; offline, it is given 24 hours to
 * reconnect, and after that the Server forgets it (its program stays on the computer). The Server forgets it as soon as the
 * Dock says it is going. A Dock older than version 65 cannot do this: revoke it (DELETE) instead.
 */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  const result = startDockRemoval(db, id, (dockId, input) => dispatchDockCommand(db, dockId, input));
  if ("error" in result) return json(result, result.error === "unknown_dock" ? 404 : 409);
  return json({ commandId: result.command.id, online: isDockLive(id) }, 202);
}
