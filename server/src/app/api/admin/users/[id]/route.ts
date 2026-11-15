import { and, eq, isNull } from "drizzle-orm";
import { getDb } from "@/db";
import { devices, users } from "@/db/schema";
import { json, notFound, requireAdmin } from "@/lib/http";
import { mergePolicy } from "@/lib/merge";
import { disconnectUser } from "@/lib/live";
import { deleteUser, getSharedPolicy, getUserPolicy } from "@/lib/policies";

export const dynamic = "force-dynamic";

/** The User, their devices, their policy and the merged result, for the admin preview. */
export async function GET(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  const user = db.select().from(users).where(eq(users.id, id)).get();
  const policy = getUserPolicy(db, id);
  if (!user || !policy) return notFound();
  const deviceRows = db.select().from(devices).where(and(eq(devices.userId, id), isNull(devices.removedAt))).all()
    .map((d) => ({ ...d, features: JSON.parse(d.features) as string[] }));
  return json({
    user: { id: user.id, name: user.name, createdAt: user.createdAt },
    devices: deviceRows,
    policy,
    effective: mergePolicy(getSharedPolicy(db), policy),
  });
}

/** Removes the User and everything that belongs to them: tokens, logs and policy. Refused (409 `has_devices`) while they still have devices; remove those first. */
export async function DELETE(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  // Their tablets would be cut loose: still enforcing the last policy, with no way to remove the Guard from the panel. Remove the devices first.
  if (db.select({ id: devices.id }).from(devices).where(and(eq(devices.userId, id), isNull(devices.removedAt))).get()) return json({ error: "has_devices" }, 409);
  if (!deleteUser(db, id)) return notFound();
  disconnectUser(id);
  return new Response(null, { status: 204 });
}
