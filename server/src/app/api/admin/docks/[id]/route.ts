import { getDb } from "@/db";
import { disconnectDock } from "@/lib/dock-live";
import { revokeDock } from "@/lib/docks";
import { json, notFound, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

/** Revokes a Dock: its token stops working and its connection is dropped. */
export async function DELETE(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  if (!revokeDock(getDb(), id)) return notFound();
  disconnectDock(id);
  return json({ ok: true });
}
