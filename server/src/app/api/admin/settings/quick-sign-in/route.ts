import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { clearQuickSignIn, isTypeableEmail, isTypeablePassword, quickSignInState, setQuickEmail, setQuickPassword, setQuickSignInEnabled } from "@/lib/quick-sign-in";

export const dynamic = "force-dynamic";

const input = z.strictObject({ enabled: z.boolean().optional(), email: z.string().min(1).max(300).optional(), password: z.string().min(1).max(200).optional() })
  .refine((v) => v.enabled !== undefined || v.email !== undefined || v.password !== undefined, { message: "enabled, email or password is required" });

/** Whether it is switched on, the saved email, and whether a password is saved. The password itself is never returned. */
export function GET(req: Request) {
  return requireAdmin(req) ?? json(quickSignInState(getDb()));
}

/** Switches it on or off, and saves the email and/or password the Dock types into a tablet. Each has to be typeable with `adb shell input text` (printable ASCII). One that is left out stays as it was. */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const { enabled, email, password } = body.data;
  if (email !== undefined && !isTypeableEmail(email)) return json({ error: "untypeable_email" }, 400);
  if (password !== undefined && !isTypeablePassword(password)) return json({ error: "untypeable_password" }, 400);
  const db = getDb();
  if (enabled !== undefined) setQuickSignInEnabled(db, enabled);
  if (email !== undefined) setQuickEmail(db, email);
  if (password !== undefined) setQuickPassword(db, password);
  return json(quickSignInState(db));
}

/** Forgets the email and password (it stays switched on or off). */
export function DELETE(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const db = getDb();
  clearQuickSignIn(db);
  return json(quickSignInState(db));
}
