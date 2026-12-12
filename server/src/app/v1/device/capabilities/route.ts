import { eq } from "drizzle-orm";
import { getDb } from "@/db";
import { devices } from "@/db/schema";
import { authenticateDevice } from "@/lib/device-auth";
import { parseBody, unauthorized } from "@/lib/http";
import { capabilitiesInput } from "@/lib/validate";
import { signed } from "@/lib/signed";

async function put(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const body = await parseBody(req, capabilitiesInput);
  if ("error" in body) return body.error;
  const c = body.data;
  db.update(devices)
    .set({ platform: c.platform, version: c.version, osVersion: c.osVersion ?? null, features: JSON.stringify([...new Set(c.features)]) })
    .where(eq(devices.id, who.deviceId)).run();
  return new Response(null, { status: 204 });
}

export const PUT = signed(put);
