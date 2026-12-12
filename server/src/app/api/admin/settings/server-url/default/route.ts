import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { adoptAddress } from "@/lib/server-check";
import { parseServerUrl } from "@/lib/server-url";

export const dynamic = "force-dynamic";

const input = z.strictObject({ serverUrl: z.string().max(300) });

/** The panel offers the address it was opened on. It is saved only if no address was ever chosen and it checks out. */
export async function POST(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const url = parseServerUrl(body.data.serverUrl);
  if (!url) return json({ error: "invalid_server_url" }, 400);
  return json({ saved: await adoptAddress(getDb(), url) });
}
