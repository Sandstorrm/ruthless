import { onPanelChange } from "@/lib/panel-events";
import { requireAdmin } from "@/lib/http";

export const dynamic = "force-dynamic";

const KEEPALIVE_MS = 20_000;

/**
 * Server-sent events for the panel: a `changed` event whenever something the panel shows changed, so an open page reads its
 * data again at once (see `auto-refresh.tsx`). Carries no data. A comment line every 20 s keeps proxies from closing it.
 */
export function GET(req: Request) {
  const denied = requireAdmin(req);
  if (denied) return denied;
  const enc = new TextEncoder();
  let off = () => {};
  let timer: ReturnType<typeof setInterval> | undefined;
  const stream = new ReadableStream<Uint8Array>({
    start(controller) {
      const send = (text: string) => controller.enqueue(enc.encode(text));
      send("retry: 2000\n: ok\n\n");
      off = onPanelChange(() => send("event: changed\ndata: 1\n\n"));
      timer = setInterval(() => send(": keepalive\n\n"), KEEPALIVE_MS);
      req.signal.addEventListener("abort", () => { off(); clearInterval(timer); try { controller.close(); } catch { /* already closed */ } });
    },
    cancel() {
      off();
      clearInterval(timer);
    },
  });
  return new Response(stream, { headers: { "Content-Type": "text/event-stream", "Cache-Control": "no-store, no-transform", Connection: "keep-alive", "X-Accel-Buffering": "no" } });
}
