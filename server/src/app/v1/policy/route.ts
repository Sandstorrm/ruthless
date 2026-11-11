import { getDb } from "@/db";
import { authenticateDevice } from "@/lib/device-auth";
import { json, unauthorized } from "@/lib/http";
import { buildBundle } from "@/lib/policies";

export async function GET(req: Request) {
  const db = getDb();
  const who = authenticateDevice(db, req);
  if (!who) return unauthorized();
  const bundle = buildBundle(db, who.userId);
  if (!bundle) return unauthorized();
  const ifVersion = new URL(req.url).searchParams.get("ifVersion");
  if (ifVersion !== null && /^\d+$/.test(ifVersion) && Number(ifVersion) === bundle.bundleVersion) {
    return new Response(null, { status: 304, headers: { "Cache-Control": "no-store" } });
  }
  return json(bundle);
}
