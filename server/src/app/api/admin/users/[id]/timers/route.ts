import { eq } from "drizzle-orm";
import { getDb } from "@/db";
import { users } from "@/db/schema";
import { json, notFound, requireAdmin } from "@/lib/http";
import { userTimers } from "@/lib/timers";

export const dynamic = "force-dynamic";

/** What the User's devices last reported: today's usage per app and the timed grants running now. */
export async function GET(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  if (!db.select().from(users).where(eq(users.id, id)).get()) return notFound();
  return json(userTimers(db, id));
}
