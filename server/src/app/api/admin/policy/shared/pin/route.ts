import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { setPin } from "@/lib/policies";

export const dynamic = "force-dynamic";

const input = z.strictObject({ pin: z.string().regex(/^\d{4,8}$/) });

/** Sets the shared offline PIN and leaves the rest of the shared policy alone. */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  setPin(getDb(), "shared", body.data.pin);
  return json({ ok: true });
}

/** Clears the shared PIN. Users with their own PIN keep it; everyone else has none. */
export function DELETE(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  setPin(getDb(), "shared", null);
  return json({ ok: true });
}
