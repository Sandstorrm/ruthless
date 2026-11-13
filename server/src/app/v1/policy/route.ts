import { getDb } from "@/db";
import { authenticateDevice } from "@/lib/device-auth";
import { json, unauthorized } from "@/lib/http";
import { buildBundle } from "@/lib/policies";
import { dockUninstalls } from "@/lib/dock-uninstall";
import { removalPending } from "@/lib/remove-device";

export async function GET(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const bundle = buildBundle(db, who.userId);
  if (!bundle) return unauthorized();
  // The admin asked for this device to be removed: say so every time, even when nothing else changed.
  if (removalPending(db, who.deviceId)) return json({ ...bundle, removalRequested: true, ...(dockUninstalls(db, who.deviceId) && { uninstallByDock: true }) });
  const ifVersion = new URL(req.url).searchParams.get("ifVersion");
  if (ifVersion !== null && /^\d+$/.test(ifVersion) && Number(ifVersion) === bundle.bundleVersion) {
    return new Response(null, { status: 304, headers: { "Cache-Control": "no-store" } });
  }
  return json(bundle);
}
