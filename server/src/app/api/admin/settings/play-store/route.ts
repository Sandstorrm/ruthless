import { z } from "zod";
import { getDb } from "@/db";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { notifyPolicyChanged } from "@/lib/live";
import { getPlayStoreWhileDocked, setPlayStoreWhileDocked } from "@/lib/play-store-setting";
import { bumpAllBundles } from "@/lib/policies";

export const dynamic = "force-dynamic";

const input = z.strictObject({ whileDocked: z.boolean() });

export function GET(req: Request) {
  return requireAdmin(req) ?? json({ whileDocked: getPlayStoreWhileDocked(getDb()) });
}

/** Sets whether a blocked Play Store is unhidden while a tablet is docked with its screen off. Every Guard gets it with its next policy pull; online ones are told to pull now. */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const db = getDb();
  setPlayStoreWhileDocked(db, body.data.whileDocked);
  bumpAllBundles(db);
  notifyPolicyChanged(db);
  return json(body.data);
}
