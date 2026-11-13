import { getDb } from "@/db";
import { json, requireAdmin } from "@/lib/http";
import { runLive } from "@/lib/live-tools";

export const dynamic = "force-dynamic";

/** Plays the find-it sound on the tablet, even on silent. `?seconds=` is 1 to 120 (default 20); `?stop=1` ends it. */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const q = new URL(req.url).searchParams;
  const seconds = q.get("stop") ? 0 : Math.min(120, Math.max(1, Math.trunc(Number(q.get("seconds") ?? 20)) || 20));
  const r = await runLive(getDb(), id, { type: "find_it", params: { seconds } }, 8_000);
  if (!r.ok) return json({ error: r.reason, detail: r.detail }, r.reason === "not_found" ? 404 : r.reason === "timeout" ? 504 : 409);
  return json({ ok: true, detail: r.detail });
}
