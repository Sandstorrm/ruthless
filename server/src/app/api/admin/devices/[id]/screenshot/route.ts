import { getDb } from "@/db";
import { json, requireAdmin } from "@/lib/http";
import { runLive, takeScreenshot } from "@/lib/live-tools";

export const dynamic = "force-dynamic";

const REASONS = {
  offline: [409, "The device is offline."],
  not_found: [404, "No such device."],
  timeout: [504, "The device did not answer in time."],
  refused: [409, "This Guard cannot take screenshots yet."],
  failed: [502, "The device could not take the screenshot."],
} as const;

/** Asks the tablet for a screenshot and answers with the JPEG. Nothing is stored. */
export async function POST(req: Request, ctx: { params: Promise<{ id: string }> }) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const { id } = await ctx.params;
  const r = await runLive(getDb(), id, { type: "screenshot" });
  if (!r.ok) {
    const [status, message] = REASONS[r.reason];
    return json({ error: r.reason, message, detail: r.detail }, status);
  }
  const bytes = takeScreenshot(r.commandId);
  if (!bytes) return json({ error: "failed", message: "The device said it was done but sent no picture.", detail: r.detail }, 502);
  return new Response(new Uint8Array(bytes), { headers: { "Content-Type": "image/jpeg", "Cache-Control": "no-store" } });
}
