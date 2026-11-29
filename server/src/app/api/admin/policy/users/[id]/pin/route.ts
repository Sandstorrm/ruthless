import { z } from "zod";
import { getDb } from "@/db";
import { json, notFound, parseBody, requireAdmin } from "@/lib/http";
import { setPin } from "@/lib/policies";

export const dynamic = "force-dynamic";

const input = z.strictObject({ pin: z.string().regex(/^\d{4,8}$/) });

/** Sets this User's own PIN, which replaces the shared one. The rest of their policy is left alone. */
export async function PUT(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const id = (await ctx.params).id;
  const done = setPin(getDb(), id, body.data.pin);
  return done ? json({ ok: true }) : notFound();
}

/** Clears this User's own PIN, so their devices follow the shared PIN. */
export async function DELETE(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  return setPin(getDb(), (await ctx.params).id, null) ? json({ ok: true }) : notFound();
}
