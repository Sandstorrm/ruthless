import { getDb } from "@/db";
import { dispatchDockCommand } from "@/lib/dock-live";
import { json, requireAdmin } from "@/lib/http";
import { startTypePassword } from "@/lib/quick-sign-in";

export const dynamic = "force-dynamic";

const STATUS = { disabled: 409, unknown_device: 404, nothing_saved: 409, not_docked: 409, dock_offline: 409 } as const;

/** Has the Dock that sees this device's tablet type the Quick sign in password into the field the person has tapped. */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  const result = startTypePassword(db, id, (dockId, input) => dispatchDockCommand(db, dockId, input));
  if ("error" in result) return json(result, STATUS[result.error]);
  return json({ commandId: result.command.id, dockId: result.dockId }, 202);
}
