import { getDb } from "@/db";
import { json, requireAdmin } from "@/lib/http";
import { listFlags, listLogs, parseLogCursor } from "@/lib/logs";

export const dynamic = "force-dynamic";

const intParam = (v: string | null) => (v !== null && /^\d+$/.test(v) ? Number(v) : undefined);

/** Query: userId, deviceId, type, q (text search), since, before (ts, ms), cursor (from the last entry of a page: `ts.seq.deviceId`; unlike `before` it loses nothing at a page edge), limit (default 100, max 500). Entries are newest first. */
export function GET(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const p = new URL(req.url).searchParams;
  const db = getDb();
  const scope = { userId: p.get("userId") ?? undefined, deviceId: p.get("deviceId") ?? undefined };
  const limit = Math.min(intParam(p.get("limit")) ?? 100, 500);
  return json({
    entries: listLogs(db, { ...scope, type: p.get("type") ?? undefined, text: p.get("q") ?? undefined, since: intParam(p.get("since")), before: intParam(p.get("before")), cursor: parseLogCursor(p.get("cursor")), limit }),
    flags: listFlags(db, { ...scope, limit: 100 }),
  });
}
