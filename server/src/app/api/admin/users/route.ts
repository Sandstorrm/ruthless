import { and, count, eq, isNull } from "drizzle-orm";
import { z } from "zod";
import { getDb } from "@/db";
import { devices, users } from "@/db/schema";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { createUser } from "@/lib/policies";

export const dynamic = "force-dynamic";

export function GET(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const rows = getDb()
    .select({ id: users.id, name: users.name, createdAt: users.createdAt, devices: count(devices.id) })
    .from(users).leftJoin(devices, and(eq(devices.userId, users.id), isNull(devices.removedAt))).groupBy(users.id).orderBy(users.name).all();
  return json({ users: rows });
}

const input = z.strictObject({ name: z.string().trim().min(1).max(100) });

export async function POST(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const db = getDb();
  if (db.select().from(users).where(eq(users.name, body.data.name)).get()) return json({ error: "name_taken" }, 409);
  return json(createUser(db, body.data.name), 201);
}
