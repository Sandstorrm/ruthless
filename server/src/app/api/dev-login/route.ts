import { getDb } from "@/db";
import { tokens } from "@/db/schema";
import { SESSION_COOKIE, SESSION_MS } from "@/lib/admin-auth";
import { notFound } from "@/lib/http";
import { hashToken, newToken } from "@/lib/tokens";

export const dynamic = "force-dynamic";

/**
 * Development only: open /api/dev-login in a browser to get an admin session without typing the password, so the panel
 * can be tried in a browser with its own extensions. It answers 404 unless the server runs outside production AND
 * RUTHLESS_DEV_LOGIN=1 is set, so a deployed server never has it.
 */
export function GET() {
  if (process.env.NODE_ENV === "production" || process.env.RUTHLESS_DEV_LOGIN !== "1") return notFound();
  const token = newToken();
  const now = Date.now();
  getDb().insert(tokens).values({ kind: "admin", hash: hashToken(token), createdAt: now, expiresAt: now + SESSION_MS }).run();
  return new Response(null, {
    status: 302,
    headers: { Location: "/", "Set-Cookie": `${SESSION_COOKIE}=${token}; Path=/; HttpOnly; SameSite=Strict; Max-Age=${SESSION_MS / 1000}` },
  });
}
