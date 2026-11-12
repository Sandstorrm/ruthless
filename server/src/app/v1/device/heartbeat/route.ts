import { getDb } from "@/db";
import { authenticateDevice } from "@/lib/device-auth";
import { recordHeartbeat } from "@/lib/heartbeat";
import { parseBody, unauthorized } from "@/lib/http";
import { heartbeatInput } from "@/lib/validate";

export async function POST(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const body = await parseBody(req, heartbeatInput);
  if ("error" in body) return body.error;
  recordHeartbeat(db, who.deviceId, body.data);
  return new Response(null, { status: 204 });
}
