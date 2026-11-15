import { getDb } from "@/db";
import { latestAlertId, listAlerts } from "@/lib/alerts";
import { json, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

/**
 * The alert history, oldest first. `?since=<id>` returns the alerts after that id (for a client catching up); with no
 * `since` it returns the newest `limit` (default 50, at most 500). `latestId` is the newest alert's id, 0 when there is none.
 */
export function GET(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const q = new URL(req.url).searchParams;
  const since = q.get("since");
  const limit = q.get("limit");
  if (since !== null && !/^\d{1,15}$/.test(since)) return json({ error: "invalid_since" }, 400);
  if (limit !== null && !/^\d{1,4}$/.test(limit)) return json({ error: "invalid_limit" }, 400);
  const db = getDb();
  return json({
    alerts: listAlerts(db, { ...(since !== null && { since: Number(since) }), ...(limit !== null && { limit: Number(limit) }) }),
    latestId: latestAlertId(db),
  });
}
