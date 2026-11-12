import { getDb } from "@/db";
import { startPair } from "@/lib/dock-setup";
import { dispatchDockCommand, isDockLive } from "@/lib/dock-live";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";
import { pairTabletInput } from "@/lib/validate";

export const dynamic = "force-dynamic";

const STATUS = { tablet_not_found: 404, dock_offline: 409, not_ready: 409, unknown_user: 404, name_taken: 409, user_required: 400, bad_replace: 400, already_paired: 409 } as const;

/** Queues `pair_tablet`: pairs a tablet that already has the Guard with a User, as a new device. */
export async function POST(req: Request, ctx: { params: Promise<{ id: string; serial: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id, serial } = await ctx.params;
  const body = await parseBody(req, pairTabletInput);
  if ("error" in body) return body.error;
  const db = getDb();
  const serverUrl = getSetting(db, SERVER_URL_KEY);
  if (!serverUrl) return json({ error: "server_url_required" }, 409);
  const result = startPair(db, { ...body.data, dockId: id, serial: decodeURIComponent(serial), serverUrl }, (dockId, input) => dispatchDockCommand(db, dockId, input), isDockLive(id));
  if ("error" in result) return json(result, STATUS[result.error]);
  return json({ commandId: result.command.id }, 202);
}
