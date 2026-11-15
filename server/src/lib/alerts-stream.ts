import type { Db } from "@/db";
import { latestAlertId, listAlerts, onAlert, type Alert } from "./alerts";

export const ALERT_KEEPALIVE_MS = 20_000;
/** The most a resuming client is sent in one go. A client that was away longer than that has missed alerts that were not worth a notification by now. */
const REPLAY_LIMIT = 100;

/** One server-sent event: `id:` is the alert id, so a client sends it back as `Last-Event-ID` to resume. */
export function alertEvent(a: Alert): string {
  return `id: ${a.id}\nevent: alert\ndata: ${JSON.stringify(a)}\n\n`;
}

/** Reads `Last-Event-ID` (or `?since=`): a whole number, else undefined. */
export function resumeFrom(header: string | null, query: string | null): number | undefined {
  for (const v of [header, query]) {
    if (v !== null && /^\d{1,15}$/.test(v.trim())) return Number(v.trim());
  }
  return undefined;
}

/**
 * The stream behind `GET /api/admin/alerts/stream`. With `lastId` it first replays every alert after it (oldest first, up to
 * 100), then goes live. It always sends `event: hello` with `latestId` once the replay is done, so a client with nothing
 * stored knows where "now" is and does not notify for history. A comment line every 20 s keeps proxies from closing it.
 * The replay and the subscription happen in one synchronous step, so no alert falls between them.
 */
export function alertStream(db: Db, lastId: number | undefined, signal?: AbortSignal): ReadableStream<Uint8Array> {
  const enc = new TextEncoder();
  let off = () => {};
  let timer: ReturnType<typeof setInterval> | undefined;
  const stop = () => { off(); if (timer) clearInterval(timer); };
  return new ReadableStream<Uint8Array>({
    start(controller) {
      const send = (text: string) => { try { controller.enqueue(enc.encode(text)); } catch { stop(); } };
      send("retry: 3000\n: ok\n\n");
      let sentUpTo = lastId ?? latestAlertId(db);
      if (lastId !== undefined) for (const a of listAlerts(db, { since: lastId, limit: REPLAY_LIMIT })) { send(alertEvent(a)); sentUpTo = a.id; }
      off = onAlert((a) => { if (a.id > sentUpTo) { sentUpTo = a.id; send(alertEvent(a)); } });
      send(`event: hello\ndata: ${JSON.stringify({ latestId: Math.max(sentUpTo, latestAlertId(db)) })}\n\n`);
      timer = setInterval(() => send(": keepalive\n\n"), ALERT_KEEPALIVE_MS);
      signal?.addEventListener("abort", () => { stop(); try { controller.close(); } catch { /* already closed */ } });
    },
    cancel: stop,
  });
}
