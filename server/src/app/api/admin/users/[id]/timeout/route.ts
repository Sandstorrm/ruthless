import { eq } from "drizzle-orm";
import { getDb } from "@/db";
import { users } from "@/db/schema";
import { notFound, requireAdmin } from "@/lib/http";
import { timeoutRequest } from "@/lib/timeout-route";

export const dynamic = "force-dynamic";

/** Locks all of the User's devices, makes that longer, or ends it (see `lib/timeout-route.ts`). */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  if (!db.select().from(users).where(eq(users.id, id)).get()) return notFound();
  return timeoutRequest(req, db, { userId: id });
}
