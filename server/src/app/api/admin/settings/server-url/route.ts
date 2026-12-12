import { z } from "zod";
import { getDb } from "@/db";
import type { Db } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { serverPublicKey } from "@/lib/server-key";
import { getServerUrls, setServerUrls } from "@/lib/server-addresses";
import { parseServerUrl, parseServerUrls } from "@/lib/server-url";

export const dynamic = "force-dynamic";

// `serverUrls` is the list, in the order Guards try it (an empty one clears it). `serverUrl` is the old way of saving one address.
const input = z.union([z.strictObject({ serverUrls: z.array(z.string().max(300)).max(20) }), z.strictObject({ serverUrl: z.string().max(300).nullable() })]);

function reply(db: Db) {
  const serverUrls = getServerUrls(db);
  return { serverUrl: serverUrls[0] ?? null, serverUrls, serverKey: serverPublicKey(db) };
}

export function GET(req: Request) {
  return requireAdmin(req) ?? json(reply(getDb()));
}

/** Saves the addresses Guards try, in order. The first is the Server URL the Dock and the pairing QR code use. */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const db = getDb();
  let urls: string[] | null;
  if ("serverUrls" in body.data) urls = parseServerUrls(body.data.serverUrls);
  else {
    const raw = body.data.serverUrl?.trim();
    urls = !raw ? [] : [parseServerUrl(raw)].filter((u): u is string => u !== null);
    if (raw && urls.length === 0) urls = null;
  }
  if (!urls) return json({ error: "invalid_server_url" }, 400);
  setServerUrls(db, urls);
  return json(reply(db));
}
