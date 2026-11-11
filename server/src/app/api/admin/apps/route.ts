import { getDb } from "@/db";
import { listApps } from "@/lib/apps";
import { json, requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

/** Query: userId (optional). The apps that User's devices reported, by name. */
export function GET(req: Request) {
  return requireAdmin(req) ?? json({ apps: listApps(getDb(), new URL(req.url).searchParams.get("userId") ?? undefined) });
}
