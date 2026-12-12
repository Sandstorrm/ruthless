import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { checkAddress } from "@/lib/server-check";
import { parseServerUrl } from "@/lib/server-url";

export const dynamic = "force-dynamic";

const input = z.strictObject({ serverUrl: z.string().max(300) });

/** Asks one address for `/v1/hello` and says whether it answers as this Server. Nothing is saved. */
export async function POST(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const url = parseServerUrl(body.data.serverUrl);
  if (!url) return json({ error: "invalid_server_url" }, 400);
  return json(await checkAddress(getDb(), url));
}
