import { eq, isNull } from "drizzle-orm";
import { getDb } from "@/db";
import { devices, users } from "@/db/schema";
import { json, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

export function GET(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const rows = getDb().select({ device: devices, userName: users.name }).from(devices).innerJoin(users, eq(users.id, devices.userId)).where(isNull(devices.removedAt)).all()
    .map(({ device, userName }) => ({ ...device, userName, features: JSON.parse(device.features) as string[] }));
  return json({ devices: rows });
}
