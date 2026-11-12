import { getDb } from "@/db";
import { dockBundleInfo, dockCommand, dockScript, sha256Hex } from "@/lib/dock-files";
import { createDockCode } from "@/lib/docks";
import { json, requireAdmin } from "@/lib/http";
import { SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";

export const dynamic = "force-dynamic";

/**
 * Issues a one-time Dock pairing code and the two commands that carry it: one runs the Dock in preview mode, the
 * other installs it. The commands download from the Server URL in Settings, so it must be set. The code is shown once.
 */
export async function POST(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const db = getDb();
  const serverUrl = getSetting(db, SERVER_URL_KEY);
  if (!serverUrl) return json({ error: "server_url_required" }, 409);
  const bundle = await dockBundleInfo();
  if (!bundle) return json({ error: "dock_missing" }, 404);
  const { code, expiresAt } = createDockCode(db);
  const command = (mode: "run" | "install") => dockCommand(mode, serverUrl, sha256Hex(dockScript(mode, serverUrl, bundle.sha256)), code);
  return json({ code, expiresAt, serverUrl, run: command("run"), install: command("install") }, 201);
}
