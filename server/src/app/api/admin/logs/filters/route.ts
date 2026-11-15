import { getDb } from "@/db";
import { json, requireAdmin } from "@/lib/http";
import { logFilters } from "@/lib/log-filters";

export const dynamic = "force-dynamic";

/**
 * Query: userId, deviceId (both optional). What the Logs page has besides the entries: every User, the devices to pick from
 * (the User's, with `userId`), the device the filter ends on (`deviceId` is dropped when it belongs to another User) and the
 * open log chain problems of that scope grouped by device and kind (`flagGroups`).
 */
export function GET(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const p = new URL(req.url).searchParams;
  return json(logFilters(getDb(), { userId: p.get("userId") ?? undefined, deviceId: p.get("deviceId") ?? undefined }));
}
