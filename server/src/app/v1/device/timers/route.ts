import { getDb } from "@/db";
import { authenticateDevice } from "@/lib/device-auth";
import { json, parseBody, unauthorized } from "@/lib/http";
import { othersUsage, storeTimers } from "@/lib/timers";
import { timersReportInput } from "@/lib/validate";
import { signed } from "@/lib/signed";

async function put(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const body = await parseBody(req, timersReportInput);
  if ("error" in body) return body.error;
  storeTimers(db, who.deviceId, body.data);
  return json(othersUsage(db, who.deviceId, who.userId, body.data.day));
}

export const PUT = signed(put);
