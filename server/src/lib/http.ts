import type { z } from "zod";
import { getDb } from "@/db";
import { requestAdminToken, validSession } from "./admin-auth";

export function json(data: unknown, status = 200, headers?: HeadersInit): Response {
  return Response.json(data, { status, headers: { "Cache-Control": "no-store", ...headers } });
}

export const unauthorized = () => json({ error: "unauthorized" }, 401, { "WWW-Authenticate": "Bearer" });
export const notFound = () => json({ error: "not_found" }, 404);

/** Reads and validates a JSON body. */
export async function parseBody<S extends z.ZodType>(req: Request, schema: S): Promise<{ data: z.infer<S> } | { error: Response }> {
  let raw: unknown;
  try {
    raw = await req.json();
  } catch {
    return { error: json({ error: "invalid_json" }, 400) };
  }
  const r = schema.safeParse(raw);
  if (!r.success) return { error: json({ error: "invalid_body", issues: r.error.issues }, 400) };
  return { data: r.data };
}

/** Returns a 401 response if the request has no valid admin session, else null. */
export function requireAdmin(req: Request): Response | null {
  return validSession(getDb(), requestAdminToken(req)) ? null : unauthorized();
}
