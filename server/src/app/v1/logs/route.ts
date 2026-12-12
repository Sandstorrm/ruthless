import { getDb } from "@/db";
import { authenticateDevice } from "@/lib/device-auth";
import { json, parseBody, unauthorized } from "@/lib/http";
import { ingestLogs } from "@/lib/logs";
import { logUploadInput } from "@/lib/validate";
import { signed } from "@/lib/signed";

async function post(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const body = await parseBody(req, logUploadInput);
  if ("error" in body) return body.error;
  const result = ingestLogs(db, who.deviceId, body.data.entries);
  if (result.flagged.length > 0) {
    console.warn(`[ruthless] Log chain problems for device ${who.deviceId}: ${result.flagged.map((f) => `${f.kind}@${f.seq}`).join(", ")}`);
  }
  return json(result);
}

export const POST = signed(post);
