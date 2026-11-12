import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { deleteSetting, getSetting, setSetting } from "@/lib/settings";
import { parseServerUrl, SERVER_URL_KEY } from "@/lib/server-url";

export const dynamic = "force-dynamic";

const input = z.strictObject({ serverUrl: z.string().max(300).nullable() });

export function GET(req: Request) {
  return requireAdmin(req) ?? json({ serverUrl: getSetting(getDb(), SERVER_URL_KEY) ?? null });
}

/** Saves the Server URL, or clears it with `null` (or an empty string). */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const db = getDb();
  const raw = body.data.serverUrl?.trim();
  if (!raw) {
    deleteSetting(db, SERVER_URL_KEY);
    return json({ serverUrl: null });
  }
  const serverUrl = parseServerUrl(raw);
  if (!serverUrl) return json({ error: "invalid_server_url" }, 400);
  setSetting(db, SERVER_URL_KEY, serverUrl);
  return json({ serverUrl });
}
