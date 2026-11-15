import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { buildSetupQr } from "@/lib/setup-qr";

export const dynamic = "force-dynamic";

const input = z.strictObject({ pairingToken: z.string().min(1).max(200) });

/**
 * The text of the setup wizard QR code for a pairing token the panel just made. It carries the Wi-Fi password, so it is
 * made on request and sent only to a signed-in admin, never put in a page.
 */
export async function POST(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const result = await buildSetupQr(getDb(), body.data.pairingToken);
  return "error" in result ? json(result, 409) : json(result);
}
