import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { clearFamilyPassword, hasFamilyPassword, isTypeablePassword, setFamilyPassword } from "@/lib/family-password";

export const dynamic = "force-dynamic";

const input = z.strictObject({ password: z.string().min(1).max(200) });

/** Only whether a password is saved. The password itself is never returned. */
export function GET(req: Request) {
  return requireAdmin(req) ?? json({ set: hasFamilyPassword(getDb()) });
}

/** Saves the family account password the Dock types into a tablet. It has to be typeable with `adb shell input text` (printable ASCII). */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  if (!isTypeablePassword(body.data.password)) return json({ error: "untypeable_password" }, 400);
  setFamilyPassword(getDb(), body.data.password);
  return json({ set: true });
}

export function DELETE(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  clearFamilyPassword(getDb());
  return json({ set: false });
}
