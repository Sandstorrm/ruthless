import { and, eq, isNull } from "drizzle-orm";
import { getDb } from "@/db";
import { devices } from "@/db/schema";
import { dockingStatus } from "@/lib/docking";
import { json, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

/** The docking state of each of a User's devices: docked since, the latest checks and the penalties in force. */
export async function GET(req: Request, { params }: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const db = getDb();
  const rows = db.select({ id: devices.id }).from(devices).where(and(eq(devices.userId, (await params).id), isNull(devices.removedAt))).all();
  return json({ devices: rows.map((r) => dockingStatus(db, r.id)) });
}
