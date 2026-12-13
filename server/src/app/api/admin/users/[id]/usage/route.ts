import { eq } from "drizzle-orm";
import { getDb } from "@/db";
import { users } from "@/db/schema";
import { json, notFound, requireAdmin } from "@/lib/http";
import { usageHistory, usageHours } from "@/lib/usage-history";

export const dynamic = "force-dynamic";

/** The User's time in apps: every day there is, or with `?day=YYYY-MM-DD` that day hour by hour. */
export async function GET(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  if (!db.select().from(users).where(eq(users.id, id)).get()) return notFound();
  const day = new URL(req.url).searchParams.get("day");
  if (day === null) return json(usageHistory(db, id));
  if (!/^\d{4}-\d{2}-\d{2}$/.test(day)) return json({ error: "invalid_day" }, 400);
  return json({ day, hours: usageHours(db, id, day) });
}
