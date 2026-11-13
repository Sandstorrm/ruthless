import { eq } from "drizzle-orm";
import { getDb } from "@/db";
import { devices } from "@/db/schema";
import { latestGuard } from "@/lib/guard-build";
import { json, requireAdmin } from "@/lib/http";
import { dispatchCommand, isLive } from "@/lib/live";

export const dynamic = "force-dynamic";

const EXPIRY_MS = 30 * 60 * 1000;

/** Asks one online device to install the Guard APK the Server hosts now, without waiting for the minute sweep. */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  const d = db.select({ id: devices.id, version: devices.version, removedAt: devices.removedAt }).from(devices).where(eq(devices.id, id)).get();
  if (!d || d.removedAt !== null) return json({ error: "unknown_device" }, 404);
  const latest = await latestGuard();
  if (!latest) return json({ error: "no_apk" }, 409);
  if (d.version !== null && d.version >= latest.version) return json({ error: "up_to_date" }, 409);
  if (!isLive(id)) return json({ error: "offline" }, 409);
  const command = dispatchCommand(db, id, { type: "update_guard", params: { version: latest.version, sha256: latest.sha256, bytes: latest.size }, expiresAt: Date.now() + EXPIRY_MS });
  return command ? json({ commandId: command.id, version: latest.version }, 202) : json({ error: "unknown_device" }, 404);
}
