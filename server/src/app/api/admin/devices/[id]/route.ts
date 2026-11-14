import { z } from "zod";
import { getDb } from "@/db";
import { DEVICE_ICONS } from "@/lib/device-icons";
import { editDevice } from "@/lib/device-edit";
import { json, parseBody, requireAdmin } from "@/lib/http";
import { disconnectDevice } from "@/lib/live";
import { notifyPanel } from "@/lib/panel-events";

export const dynamic = "force-dynamic";

const input = z.strictObject({
  name: z.string().trim().min(1).max(100).optional(),
  icon: z.enum(DEVICE_ICONS).optional(),
  userId: z.string().min(1).optional(),
}).refine((b) => b.name !== undefined || b.icon !== undefined || b.userId !== undefined, "give a name, an icon or a userId");

/**
 * Renames a device, changes its icon, or moves it to another User. A moved device that is online is disconnected so that
 * it reconnects as a device of the new User and pulls that User's policy.
 */
export async function PATCH(req: Request, { params }: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const body = await parseBody(req, input);
  if ("error" in body) return body.error;
  const { id } = await params;
  const result = editDevice(getDb(), id, body.data);
  if ("error" in result) return json(result, result.error === "not_found" ? 404 : 409);
  if (result.moved) disconnectDevice(id);
  notifyPanel();
  return json({ ok: true, moved: result.moved });
}
