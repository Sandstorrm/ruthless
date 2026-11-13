import { getDb } from "@/db";
import { json, requireAdmin } from "@/lib/http";
import { parseCurrentApp, runLive } from "@/lib/live-tools";

export const dynamic = "force-dynamic";

/** Asks the tablet which app is in front. Answers `{ app, label?, screenOn? }`, with `app` null on the home screen. */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const r = await runLive(getDb(), id, { type: "current_app" }, 8_000);
  if (!r.ok) return json({ error: r.reason, detail: r.detail }, r.reason === "not_found" ? 404 : r.reason === "timeout" ? 504 : 409);
  return json(parseCurrentApp(r.detail));
}
