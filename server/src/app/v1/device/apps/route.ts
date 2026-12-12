import { getDb } from "@/db";
import { replaceDeviceApps } from "@/lib/apps";
import { authenticateDevice } from "@/lib/device-auth";
import { parseBody, unauthorized } from "@/lib/http";
import { reconcileNewApps } from "@/lib/new-apps";
import { appInventoryInput } from "@/lib/validate";
import { signed } from "@/lib/signed";

async function put(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const body = await parseBody(req, appInventoryInput);
  if ("error" in body) return body.error;
  replaceDeviceApps(db, who.deviceId, body.data.apps);
  reconcileNewApps(db);
  return new Response(null, { status: 204 });
}

export const PUT = signed(put);
