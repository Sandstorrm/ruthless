import { getDb } from "@/db";
import { dockCommands } from "@/lib/dock-commands";
import { dockBundleInfo } from "@/lib/dock-files";
import { createDockCode } from "@/lib/docks";
import { json, requireAdmin } from "@/lib/http";
import { SERVER_URL_KEY } from "@/lib/server-url";
import { getSetting } from "@/lib/settings";

export const dynamic = "force-dynamic";

/**
 * Issues a one-time Dock pairing code, the commands that carry it (run or install, Linux or macOS) and the setup link
 * for another computer. The commands download from the Server URL in Settings, so it must be set. The code is shown once.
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
  const commands = dockCommands(serverUrl, bundle.sha256, code);
  // `run` and `install` are the Linux pair, the shape an Admin app from before the per-system commands reads.
  return json({ code, expiresAt, serverUrl, run: commands.linux.run, install: commands.linux.install, macRun: commands.macos.run, link: commands.link }, 201);
}
