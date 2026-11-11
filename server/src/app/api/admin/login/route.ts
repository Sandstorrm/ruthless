import { z } from "zod";
import { getDb } from "@/db";
import { login, SESSION_COOKIE, SESSION_MS } from "@/lib/admin-auth";
import { json, parseBody } from "@/lib/http";

const input = z.strictObject({ password: z.string().min(1).max(200) });

export async function POST(req: Request) {
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const r = await login(getDb(), body.data.password);
  if (!r.ok) {
    if (r.reason === "locked") return json({ error: "locked", retryAfterMs: r.retryAfterMs }, 429, { "Retry-After": String(Math.ceil(r.retryAfterMs / 1000)) });
    return json({ error: "invalid" }, 401);
  }
  const secure = req.headers.get("x-forwarded-proto") === "https" ? "; Secure" : "";
  const cookie = `${SESSION_COOKIE}=${r.token}; Path=/; HttpOnly; SameSite=Strict; Max-Age=${SESSION_MS / 1000}${secure}`;
  return json({ token: r.token, expiresAt: r.expiresAt }, 200, { "Set-Cookie": cookie });
}
