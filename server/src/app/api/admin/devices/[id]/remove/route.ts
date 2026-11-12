import { getDb } from "@/db";
import { json, notFound, requireAdmin } from "@/lib/http";
import { isLive, nudgeDevice } from "@/lib/live";
import { requestRemoval } from "@/lib/remove-device";

export const dynamic = "force-dynamic";

/**
 * Asks a device to remove its Guard. Online, it hears at once and runs the removal. Offline, the request waits 24 hours
 * for it to reconnect; after that the server forgets the device. Either way the request is logged.
 */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  const online = isLive(id);
  if (!requestRemoval(db, id, online)) return notFound();
  if (online) nudgeDevice(db, id);
  return json({ online }, 202);
}
