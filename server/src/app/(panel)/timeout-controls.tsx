"use client";
import { JumpLink } from "@/app/jump";
import { useRouter } from "next/navigation";
import { useEffect, useState, type FormEvent } from "react";
import { Dropdown } from "@/app/dropdown";
import { useToast } from "@/app/toast";
import { span } from "@/lib/span";
import type { TimeoutDevice } from "@/lib/timeout-devices";

/** Where this browser remembers the minutes last typed for a timeout. */
const MINUTES_KEY = "ruthless.timeoutMinutes";
const MAX_MINUTES = 24 * 60;
const DEFAULT_MINUTES = "60";
/** The dropdown's choice that means every device. */
const ALL = "all";

type Body = { action: "start"; minutes?: number } | { action: "extend"; minutes: number } | { action: "end" };
interface Reply { devices: { online: boolean }[]; unable: number }

const count = (n: number) => `${n} ${n === 1 ? "device" : "devices"}`;

/** A block's first line: who is locked, and until when. */
function lockLine(group: TimeoutDevice[], now: number): string {
  const who = group.length === 1 ? group[0].name : `${group.length} devices`;
  const t = group[0].timeout!;
  if (t.startsAt > now) return `${who} ${group.length === 1 ? "locks" : "lock"} in ${span(t.startsAt - now)}`;
  return t.endsAt === null ? `${who} locked until you end it` : `${who} locked · ${span(t.endsAt - now)} left`;
}

/** Locks that end together (started together, or with no end) share one block and one set of buttons. */
function lockGroups(running: TimeoutDevice[], now: number): TimeoutDevice[][] {
  const groups = new Map<string, TimeoutDevice[]>();
  for (const d of running) {
    const t = d.timeout!;
    const key = t.startsAt > now ? `soon/${t.startsAt}/${t.endsAt}` : `on/${t.endsAt}`;
    groups.set(key, [...(groups.get(key) ?? []), d]);
  }
  return [...groups.values()];
}

/**
 * Locks devices and unlocks them: what is locked now, a block for those locked together, and the form that starts one, laid
 * out like Give extra time: which device (or all), for how many minutes (remembered; none means until ended), and Lock.
 * Picking a single locked device there also offers to end just its lock.
 */
export function TimeoutControls({ url, devices, serverNow }: {
  /** The route that starts, extends and ends for all of [devices]. */
  url: string;
  devices: TimeoutDevice[];
  /** The server's time when the page was made, so the server's HTML and the browser's agree. */
  serverNow: number;
}) {
  const toast = useToast();
  const router = useRouter();
  const [now, setNow] = useState(serverNow);
  const [target, setTarget] = useState(ALL);
  const [minutesText, setMinutesText] = useState(DEFAULT_MINUTES);
  const [busy, setBusy] = useState(false);
  useEffect(() => {
    setNow(Date.now());
    const tick = setInterval(() => setNow(Date.now()), 1000);
    try { const saved = localStorage.getItem(MINUTES_KEY); if (saved && /^\d+$/.test(saved)) setMinutesText(saved); } catch { /* No storage: the field starts at 60 each time. */ }
    return () => clearInterval(tick);
  }, []);
  const typeMinutes = (text: string) => {
    const digits = text.replace(/\D/g, "").slice(0, 4);
    setMinutesText(digits);
    try { if (digits) localStorage.setItem(MINUTES_KEY, digits); } catch { /* Not remembered. */ }
  };
  const untimed = minutesText === "";
  const minutes = Number(minutesText);
  const validMinutes = untimed || (Number.isInteger(minutes) && minutes >= 1 && minutes <= MAX_MINUTES);

  const running = devices.filter((d) => d.timeout && (d.timeout.endsAt === null || d.timeout.endsAt > now));
  /** The one device picked, or none for all of them (also once the picked one has gone). */
  const picked = devices.find((d) => d.id === target);
  const chosen = picked ? [picked] : devices;
  const capable = chosen.filter((d) => d.capable);
  const unable = chosen.filter((d) => !d.capable);

  /** Sends [body] to each of [ids], or with none named to all of them at once, and says once what came of it. */
  async function send(ids: string[] | null, body: Body) {
    setBusy(true);
    const answers = await Promise.all((ids ? ids.map((id) => `/api/admin/devices/${id}/timeout`) : [url])
      .map((to) => fetch(to, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) }).catch(() => null)));
    setBusy(false);
    const bad = answers.findIndex((r) => r?.status !== 202);
    if (bad >= 0) return toast(((await answers[bad]?.json().catch(() => null)) as { message?: string } | null)?.message ?? "Could not do that.");
    const replies = (await Promise.all(answers.map((r) => r!.json()))) as Reply[];
    const reply: Reply = { devices: replies.flatMap((r) => r.devices), unable: replies.reduce((n, r) => n + r.unable, 0) };
    const offline = reply.devices.filter((d) => !d.online).length;
    const later = !offline ? "" : body.action === "end"
      ? ` ${offline} offline: still locked until it reconnects, its time runs out or its PIN is entered.`
      : ` ${offline} offline: it follows when it reconnects.`;
    const left = reply.unable ? ` ${count(reply.unable)} cannot: update the Guard.` : "";
    toast(`${body.action === "start" ? "Timeout sent to" : body.action === "extend" ? "Time added on" : "Ended on"} ${count(reply.devices.length)}.${later}${left}`);
    router.refresh();
  }
  const why = devices.length === 0 ? "There are no devices yet."
    : capable.length === 0 ? `${chosen.length === 1 ? `${chosen[0].name} cannot` : "None of these devices can"} do a timeout yet. Update the Guard app on ${chosen.length === 1 ? "it" : "them"}.`
    : !validMinutes ? `Enter 1 to ${MAX_MINUTES} minutes, or leave it empty.`
    : null;
  function submit(e: FormEvent) {
    e.preventDefault();
    if (why === null) void send(picked ? [picked.id] : null, { action: "start", ...(!untimed && { minutes }) });
  }

  return (
    <div className="timeout-controls">
      {lockGroups(running, now).map((group) => {
        const ids = group.map((d) => d.id);
        const names = group.map((d) => d.name).join(", ");
        return (
          <div className="running-block" key={ids.join()}>
            <strong>{lockLine(group, now)}</strong>
            {group.length > 1 && <small>{names}. To end just one, pick it below.</small>}
            <div className="card-actions">
              {group[0].timeout!.endsAt !== null && [5, 15].map((m) => <button key={m} type="button" className="secondary" disabled={busy} aria-label={`${m} more minutes for ${names}`} onClick={() => send(ids, { action: "extend", minutes: m })}>+{m} min</button>)}
              <button type="button" className="danger" disabled={busy} aria-label={`End the lock on ${names}`} onClick={() => send(ids, { action: "end" })}>End</button>
            </div>
          </div>
        );
      })}
      <form className="grant-form" onSubmit={submit}>
        <Dropdown variant="outlined" label="Device to lock" value={picked?.id ?? ALL} onChange={setTarget}
          options={[{ value: ALL, label: "All devices" }, ...devices.map((d) => ({ value: d.id, label: d.name }))]} />
        <label className="field narrow"><input inputMode="numeric" value={minutesText} onChange={(e) => typeMinutes(e.target.value)} placeholder=" " autoComplete="off" aria-label="Timeout minutes" /><span>Minutes</span></label>
        <button className="danger solid" disabled={busy || why !== null}>Lock</button>
        {picked && running.includes(picked) && <button type="button" className="secondary" disabled={busy} onClick={() => send([picked.id], { action: "end" })}>End its lock</button>}
        {why && <small className="why">{why}</small>}
      </form>
      {capable.length > 0 && unable.length > 0 && <small className="why">Will not lock: {unable.map((d) => d.name).join(", ")}. Update the Guard app on {unable.length === 1 ? "it" : "them"}.</small>}
      <small className="muted">{untimed ? "No time limit: it stays locked until you end it." : "Clear the minutes to lock until you end it."} A locked screen over the whole device. Its PIN also ends it. What stays usable, the warning and the message are set under Timeout in <JumpLink href="/policy#timeout">Policy</JumpLink>.</small>
    </div>
  );
}
