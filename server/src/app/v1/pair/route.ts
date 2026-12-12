import { getDb } from "@/db";
import { json, parseBody, unauthorized } from "@/lib/http";
import { pairDevice } from "@/lib/pairing";
import { serverPublicKey } from "@/lib/server-key";
import { pairInput } from "@/lib/validate";
import { signed } from "@/lib/signed";

async function post(req: Request) {
  const body = await parseBody(req, pairInput);
  if ("error" in body) return body.error;
  const paired = pairDevice(getDb(), body.data.pairingToken);
  return paired ? json({ ...paired, serverKey: serverPublicKey(getDb()) }) : unauthorized();
}

export const POST = signed(post);
