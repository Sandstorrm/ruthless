import { getDb } from "@/db";
import { authenticateDevice } from "@/lib/device-auth";
import { unauthorized } from "@/lib/http";
import { disconnectDevice } from "@/lib/live";
import { unregisterDevice } from "@/lib/unregister";
import { signed } from "@/lib/signed";

async function post(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  unregisterDevice(db, who.deviceId);
  disconnectDevice(who.deviceId);
  return new Response(null, { status: 204 });
}

export const POST = signed(post);
