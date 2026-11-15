import { getDb } from "@/db";
import { json, notFound, requireAdmin } from "@/lib/http";
import { userTimerContext } from "@/lib/user-timer-context";

export const dynamic = "force-dynamic";

/** What the Admin app's Timers card needs besides `/timers`: the grantable apps, the daily limits in force, `canGrant` and `grantsCount`. */
export async function GET(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const context = userTimerContext(getDb(), (await ctx.params).id);
  return context ? json(context) : notFound();
}
