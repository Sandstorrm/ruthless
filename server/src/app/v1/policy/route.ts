import { eq } from "drizzle-orm";
import { getDb } from "@/db";
import { devices } from "@/db/schema";
import { penaltiesFor } from "@/lib/docking";
import { authenticateDevice } from "@/lib/device-auth";
import { json, unauthorized } from "@/lib/http";
import { buildBundle } from "@/lib/policies";
import { dockUninstalls } from "@/lib/dock-uninstall";
import { removalPending } from "@/lib/remove-device";
import { signed } from "@/lib/signed";
import { deviceTimeout } from "@/lib/timeouts";

async function get(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const built = buildBundle(db, who.userId);
  if (!built) return unauthorized();
  // What only this device's bundle carries. Both change through `bumpUserBundle`, so the version below still tells when to pull.
  const own = db.select({ dockedSince: devices.dockedSince }).from(devices).where(eq(devices.id, who.deviceId)).get();
  const penalties = penaltiesFor(db, who.deviceId);
  const timeout = deviceTimeout(db, who.deviceId);
  const bundle = {
    ...built, ...(own?.dockedSince != null && { docked: true }), ...(penalties.length > 0 && { penalties }),
    ...(timeout && { timeout: { id: timeout.id, startsAt: timeout.startsAt, ...(timeout.endsAt !== null && { endsAt: timeout.endsAt }) } }),
  };
  // The admin asked for this device to be removed: say so every time, even when nothing else changed.
  if (removalPending(db, who.deviceId)) return json({ ...bundle, removalRequested: true, ...(dockUninstalls(db, who.deviceId) && { uninstallByDock: true }) });
  const ifVersion = new URL(req.url).searchParams.get("ifVersion");
  if (ifVersion !== null && /^\d+$/.test(ifVersion) && Number(ifVersion) === bundle.bundleVersion) {
    return new Response(null, { status: 304, headers: { "Cache-Control": "no-store" } });
  }
  return json(bundle);
}

export const GET = signed(get);
