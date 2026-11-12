import { getDb } from "@/db";
import { pairDock, pairingLocked } from "@/lib/docks";
import { json, parseBody, unauthorized } from "@/lib/http";
import { dockPairInput } from "@/lib/validate";

export async function POST(req: Request) {
  if (pairingLocked()) return json({ error: "too_many_attempts" }, 429, { "Retry-After": "600" });
  const body = await parseBody(req, dockPairInput);
  if ("error" in body) return body.error;
  const { code, ...info } = body.data;
  const paired = pairDock(getDb(), code, info);
  return paired ? json(paired) : unauthorized();
}
