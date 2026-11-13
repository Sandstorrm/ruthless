import { getDb } from "@/db";
import { cancelPenalty } from "@/lib/docking";
import { json, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

/** Takes a docking penalty back. The device is told to sync, and the cancellation is written to its log. */
export async function DELETE(req: Request, { params }: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  return cancelPenalty(getDb(), (await params).id) ? json({ ok: true }) : json({ error: "not_found" }, 404);
}
