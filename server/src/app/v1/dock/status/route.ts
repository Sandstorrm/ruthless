import { getDb } from "@/db";
import { authenticateDock, reportDockStatus } from "@/lib/docks";
import { getHeartbeatMs } from "@/lib/heartbeat";
import { json, parseBody, unauthorized } from "@/lib/http";
import { dockStatusInput } from "@/lib/validate";

export async function PUT(req: Request) {
  const db = getDb();
  const who = authenticateDock(db, req);
  if (!who) return unauthorized();
  const body = await parseBody(req, dockStatusInput);
  if ("error" in body) return body.error;
  reportDockStatus(db, who.dockId, body.data);
  return json({ serverVersion: Number(process.env.RUTHLESS_VERSION), heartbeatIntervalMs: getHeartbeatMs(db) });
}
