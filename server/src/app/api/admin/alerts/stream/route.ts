import { getDb } from "@/db";
import { alertStream, resumeFrom } from "@/lib/alerts-stream";
import { requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

/**
 * Server-sent events of alerts for the Admin app's notification service: `event: alert` with one alert as JSON per event
 * and its id as the event id, `event: hello` once with `latestId`. Send `Last-Event-ID` (or `?since=`) to resume after the
 * last alert seen. Needs the admin Bearer token.
 */
export function GET(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const lastId = resumeFrom(req.headers.get("last-event-id"), new URL(req.url).searchParams.get("since"));
  return new Response(alertStream(getDb(), lastId, req.signal), {
    headers: { "Content-Type": "text/event-stream", "Cache-Control": "no-store, no-transform", Connection: "keep-alive", "X-Accel-Buffering": "no" },
  });
}
