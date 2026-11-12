import { z } from "zod";
import { getDb } from "@/db";
import { getGrantsCount, setGrantsCount } from "@/lib/grant-settings";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { notifyPolicyChanged } from "@/lib/live";
import { bumpAllBundles } from "@/lib/policies";

export const dynamic = "force-dynamic";

const input = z.strictObject({ countTowardsLimits: z.boolean() });

export function GET(req: Request) {
  return requireAdmin(req) ?? json({ countTowardsLimits: getGrantsCount(getDb()) });
}

/** Sets whether time used under a timed grant counts towards daily limits. Every Guard gets it with its next policy pull; online ones are told to pull now. */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const db = getDb();
  setGrantsCount(db, body.data.countTowardsLimits);
  bumpAllBundles(db);
  notifyPolicyChanged(db);
  return json(body.data);
}
