import { getDb } from "@/db";
import { json, parseBody, unauthorized } from "@/lib/http";
import { pairDevice } from "@/lib/pairing";
import { pairInput } from "@/lib/validate";

export async function POST(req: Request) {
  const body = await parseBody(req, pairInput);
  if ("error" in body) return body.error;
  const paired = pairDevice(getDb(), body.data.pairingToken);
  return paired ? json(paired) : unauthorized();
}
