import { z } from "zod";
import { getDb } from "@/db";
import { completeSetup, MIN_PASSWORD_LENGTH } from "@/lib/admin-auth";
import { json, parseBody } from "@/lib/http";

const input = z.strictObject({ setupCode: z.string().min(1), password: z.string().min(MIN_PASSWORD_LENGTH).max(200) });

export async function POST(req: Request) {
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const r = await completeSetup(getDb(), body.data.setupCode, body.data.password);
  if (r.ok) return json({ ok: true });
  if (r.reason === "locked") return json({ error: "locked", retryAfterMs: r.retryAfterMs }, 429, { "Retry-After": String(Math.ceil(r.retryAfterMs / 1000)) });
  if (r.reason === "already_setup") return json({ error: "already_setup" }, 409);
  return json({ error: r.reason }, r.reason === "invalid" ? 401 : 400);
}
