import { getDb } from "@/db";
import { refreshDock } from "@/lib/dock-live";
import { json, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

/**
 * The Refresh button: asks the Dock to read all its tablets again and waits (up to 10 seconds) for the report it sends back.
 * `refreshed: false` means the Dock is connected but did not answer in time, which is what a stuck Dock looks like.
 */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const result = await refreshDock(getDb(), (await ctx.params).id);
  return "error" in result ? json(result, 409) : json(result);
}
