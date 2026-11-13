import { z } from "zod";
import { getDb } from "@/db";
import { dockingStatus, setDockingEnabled } from "@/lib/docking";
import { json, parseBody, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

const input = z.strictObject({ enabled: z.boolean() });

export async function GET(req: Request, { params }: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const status = dockingStatus(getDb(), (await params).id);
  return status ? json(status) : json({ error: "not_found" }, 404);
}

/** Switches the docking rules on or off for one device, for a phone or a device that is travelling. */
export async function PUT(req: Request, { params }: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const db = getDb();
  const id = (await params).id;
  if (!setDockingEnabled(db, id, body.data.enabled)) return json({ error: "not_found" }, 404);
  return json(dockingStatus(db, id));
}
