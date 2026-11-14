import { z } from "zod";
import { getDb } from "@/db";
import { json, notFound, parseBody, requireAdmin } from "@/lib/http";
import { setPin, setPinOff } from "@/lib/policies";

export const dynamic = "force-dynamic";

const input = z.union([z.strictObject({ pin: z.string().regex(/^\d{4,8}$/) }), z.strictObject({ off: z.literal(true) })]);

/** Sets this User's own PIN, which replaces the shared one, or `{ "off": true }` to give them no PIN at all. The rest of their policy is left alone. */
export async function PUT(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const id = (await ctx.params).id;
  const done = "off" in body.data ? setPinOff(getDb(), id) : setPin(getDb(), id, body.data.pin);
  return done ? json({ ok: true }) : notFound();
}

/** Clears this User's own PIN (and Off), so their devices follow the shared PIN if there is one. */
export async function DELETE(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  return setPin(getDb(), (await ctx.params).id, null) ? json({ ok: true }) : notFound();
}
