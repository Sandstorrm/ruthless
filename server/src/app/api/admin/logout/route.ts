import { getDb } from "@/db";
import { logout, requestAdminToken, SESSION_COOKIE } from "@/lib/admin-auth";
import { json } from "@/lib/http";

export async function POST(req: Request) {
  const token = requestAdminToken(req);
  if (token) logout(getDb(), token);
  return json({ ok: true }, 200, { "Set-Cookie": `${SESSION_COOKIE}=; Path=/; HttpOnly; SameSite=Strict; Max-Age=0` });
}
