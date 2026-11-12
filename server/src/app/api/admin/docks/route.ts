import { getDb } from "@/db";
import { json, requireAdmin } from "@/lib/http";
import { dockCards } from "@/lib/panel";

export const dynamic = "force-dynamic";

/** The paired Docks with their online state and the tablets each one sees. */
export function GET(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  return json({ docks: dockCards(getDb()), serverVersion: Number(process.env.RUTHLESS_VERSION) });
}
