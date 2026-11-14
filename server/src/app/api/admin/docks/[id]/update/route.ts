import { getDb } from "@/db";
import { dispatchDockCommand, isDockLive } from "@/lib/dock-live";
import { latestDock, startDockUpdate } from "@/lib/dock-update";
import { json, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

/** The panel's Update button: asks one online Dock to fetch the bundle this Server hosts and restart on it. */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  const latest = await latestDock();
  if (!latest) return json({ error: "no_bundle" }, 409);
  const result = startDockUpdate(db, id, { latest, isLive: isDockLive, dispatch: (dockId, input) => dispatchDockCommand(db, dockId, input) });
  if ("error" in result) return json(result, result.error === "unknown_dock" ? 404 : 409);
  return json({ commandId: result.command.id, version: latest.version }, 202);
}
