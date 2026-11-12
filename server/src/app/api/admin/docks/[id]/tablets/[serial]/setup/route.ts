import { getDb } from "@/db";
import { startSetup } from "@/lib/dock-setup";
import { apkInfo } from "@/lib/dock-files";
import { dispatchDockCommand, isDockLive } from "@/lib/dock-live";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { guardApkUrl, SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";
import { setupTabletInput } from "@/lib/validate";

export const dynamic = "force-dynamic";

const STATUS = { tablet_not_found: 404, dock_offline: 409, not_ready: 409, unknown_user: 404, name_taken: 409, user_required: 400, bad_replace: 400 } as const;

/**
 * Starts setting up a tablet the Dock can see: queues `setup_tablet` for the Dock. Choose a User (or a new User's name);
 * `replaceDeviceIds` lists the User's devices to remove once the new one has paired. Poll the Dock's commands for the result.
 */
export async function POST(req: Request, ctx: { params: Promise<{ id: string; serial: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id, serial } = await ctx.params;
  const body = await parseBody(req, setupTabletInput);
  if ("error" in body) return body.error;
  const db = getDb();
  const serverUrl = getSetting(db, SERVER_URL_KEY);
  if (!serverUrl) return json({ error: "server_url_required" }, 409);
  const apk = await apkInfo();
  if (!apk) return json({ error: "apk_missing" }, 404);
  const result = startSetup(db, {
    ...body.data, dockId: id, serial: decodeURIComponent(serial), serverUrl, apkUrl: guardApkUrl(serverUrl), apkSha256: apk.sha256,
  }, (dockId, input) => dispatchDockCommand(db, dockId, input), isDockLive(id));
  if ("error" in result) return json(result, STATUS[result.error]);
  return json({ commandId: result.command.id, userId: result.userId }, 202);
}
