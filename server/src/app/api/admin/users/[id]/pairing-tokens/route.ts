import { eq } from "drizzle-orm";
import { z } from "zod";
import { getDb } from "@/db";
import { users } from "@/db/schema";
import { DEVICE_ICONS } from "@/lib/device-icons";
import { json, notFound, parseBody, requireAdmin } from "@/lib/http";
import { createPairingToken } from "@/lib/pairing";

const input = z.strictObject({
  deviceName: z.string().trim().min(1).max(100).optional(),
  deviceIcon: z.enum(DEVICE_ICONS).optional(),
  expiresInMinutes: z.int().min(1).max(7 * 24 * 60).optional(),
});

export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const db = getDb();
  if (!db.select().from(users).where(eq(users.id, id)).get()) return notFound();
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const { deviceName, deviceIcon, expiresInMinutes } = body.data;
  return json(createPairingToken(db, id, { deviceName, deviceIcon, ttlMs: expiresInMinutes && expiresInMinutes * 60_000 }), 201);
}
