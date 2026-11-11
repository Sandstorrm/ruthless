import { getDb } from "@/db";
import { json, notFound, parseBody, requireAdmin } from "@/lib/http";
import { getUserPolicy, setUserPolicy } from "@/lib/policies";
import { userPolicyInput } from "@/lib/validate";

export const dynamic = "force-dynamic";

export async function GET(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const policy = getUserPolicy(getDb(), (await ctx.params).id);
  return policy ? json(policy) : notFound();
}

/** Replaces the whole User policy. `version` is assigned by the server. */
export async function PUT(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, userPolicyInput);
  if ("error" in body) return body.error;
  const policy = setUserPolicy(getDb(), (await ctx.params).id, body.data);
  return policy ? json(policy) : notFound();
}
