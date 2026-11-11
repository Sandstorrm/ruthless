import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { getSharedPolicy, setSharedPolicy } from "@/lib/policies";
import { sharedPolicyInput } from "@/lib/validate";

export const dynamic = "force-dynamic";

export function GET(req: Request) {
  return requireAdmin(req) ?? json(getSharedPolicy(getDb()));
}

/** Replaces the whole shared policy. `version` is assigned by the server. */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, sharedPolicyInput);
  if ("error" in body) return body.error;
  return json(setSharedPolicy(getDb(), body.data));
}
