import { getDb } from "@/db";
import { json, notFound, requireAdmin } from "@/lib/http";
import { disconnectDevice } from "@/lib/live";
import { forgetPendingNow } from "@/lib/remove-device";

export const dynamic = "force-dynamic";

/**
 * "Remove now" for a device whose removal is pending and has not happened, such as a tablet that was wiped or lost.
 * The server forgets it at once instead of waiting 24 hours. Its token stops working and its logs stay.
 */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  if (!forgetPendingNow(getDb(), id)) return notFound();
  disconnectDevice(id);
  return json({ ok: true });
}
