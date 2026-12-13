import { and, eq, isNull } from "drizzle-orm";
import { getDb } from "@/db";
import { devices } from "@/db/schema";
import { notFound, requireAdmin } from "@/lib/http";
import { timeoutRequest } from "@/lib/timeout-route";

export const dynamic = "force-dynamic";

/** Locks one device, makes that longer, or ends it (see `lib/timeout-route.ts`). */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  if (!db.select().from(devices).where(and(eq(devices.id, id), isNull(devices.removedAt))).get()) return notFound();
  return timeoutRequest(req, db, { deviceId: id });
}
