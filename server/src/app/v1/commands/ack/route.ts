import { getDb } from "@/db";
import { recordAck } from "@/lib/commands";
import { authenticateDevice } from "@/lib/device-auth";
import { parseBody, unauthorized } from "@/lib/http";
import { commandAcksInput } from "@/lib/validate";

export async function POST(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const body = await parseBody(req, commandAcksInput);
  if ("error" in body) return body.error;
  for (const ack of body.data.acks) recordAck(db, who.deviceId, ack);
  return new Response(null, { status: 204 });
}
