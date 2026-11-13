import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { dismissFlags } from "@/lib/logs";

export const dynamic = "force-dynamic";

const input = z.strictObject({ userId: z.string().min(1).optional(), deviceId: z.string().min(1).optional() });

/**
 * Dismisses the open log chain problems, of one User, one device or (with no body fields) all of them. The flags and
 * entries are kept, and each device touched gets a `flags_dismissed` entry.
 */
export async function POST(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  return json({ dismissed: dismissFlags(getDb(), body.data) });
}
