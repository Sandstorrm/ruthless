import { z } from "zod";
import { getDb } from "@/db";
import { getHeartbeatMs, HEARTBEAT_MAX_MS, HEARTBEAT_MIN_MS, setHeartbeatMs } from "@/lib/heartbeat";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { notifyPolicyChanged } from "@/lib/live";
import { bumpAllBundles } from "@/lib/policies";

export const dynamic = "force-dynamic";

const input = z.strictObject({ intervalMs: z.int().min(HEARTBEAT_MIN_MS).max(HEARTBEAT_MAX_MS) });

export function GET(req: Request) {
  return requireAdmin(req) ?? json({ intervalMs: getHeartbeatMs(getDb()) });
}

/** Sets how often Guards send a heartbeat, from 1 second to 1 hour. Every Guard gets it with its next policy pull; online ones are told to pull now. */
export async function PUT(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const db = getDb();
  setHeartbeatMs(db, body.data.intervalMs);
  bumpAllBundles(db);
  notifyPolicyChanged(db);
  return json({ intervalMs: body.data.intervalMs });
}
