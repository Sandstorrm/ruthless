"use client";
import { useCallback, useEffect, useMemo, useState, type FormEvent, type ReactNode } from "react";
import { Dropdown } from "@/app/dropdown";
import { EmptyState } from "@/app/empty-state";
import { useToast } from "@/app/toast";
import { UsageNote } from "@/app/usage-note";
import { span } from "@/lib/span";
import { POLICY_SAVED } from "@/lib/timer-rules";
import type { UserTimers } from "@/lib/timers";
import type { UsageHistory } from "@/lib/usage-history";
import { UsageChart } from "./usage-chart";

interface AppRow {
  id: string;
  label: string;
}

const MIN = 60_000;
/** How often the numbers are fetched. The Guard reports usage about every 30 seconds while it changes. */
const POLL_MS = 5_000;
/** Where this browser remembers the minutes last typed in Give extra time. */
const MINUTES_KEY = "ruthless.grantMinutes";
const MAX_MINUTES = 24 * 60;

/**
 * Used time against a limit. The darker part is time used, the paler part after it is time still available from a running
 * grant. The track grows past the limit to hold both, so a grant lengthens it at once.
 */
function Meter({ normal, granted, limit, extra, label }: { normal: number; granted: number; limit: number; extra: number; label: string }) {
  const used = normal + granted;
  const base = Math.max(limit, used);
  const total = Math.max(base + extra, 1);
  const pct = (ms: number) => `${(ms / total) * 100}%`;
  return (
    <div className="meter" role="progressbar" aria-label={label} aria-valuemin={0} aria-valuemax={total} aria-valuenow={used}>
      <span className="fill" style={{ left: 0, width: pct(normal) }} />
      {granted > 0 && <span className="fill granted" style={{ left: pct(normal), width: pct(granted) }} />}
      {extra > 0 && <span className="fill avail" style={{ left: pct(base), width: pct(extra) }} />}
    </div>
  );
}

/**
 * What is running for a User now: timed grants (with extend and end), time in apps (today against each daily limit, and
 * every day before), buttons to grant an app for a while, and the timeout that locks the devices altogether. A grant goes to all of the
 * User's devices, as their limits are shared.
 */
export function TimersCard({ userId, apps, limits, initial, history, canGrant, grantsCount, noUsage = [], serverNow, timeout }: {
  userId: string;
  apps: AppRow[];
  /** Daily limit in minutes per app id, from the User's effective policy. */
  limits: Record<string, number>;
  initial: UserTimers;
  /** Time in apps over every day there is, for the Usage chart. */
  history: UsageHistory;
  canGrant: boolean;
  /** Whether time used under a grant counts towards a daily limit (Settings). */
  grantsCount: boolean;
  /** Devices that cannot count usage until they have been on a Dock. */
  noUsage?: string[];
  /** The server's time when the page was made. The first render uses it, so the server's HTML and the browser's agree; the clock ticks from the real time right after. */
  serverNow: number;
  /** What locks and unlocks the devices (TimeoutControls), shown here with the other things that run on time. */
  timeout: ReactNode;
}) {
  const toast = useToast();
  const [data, setData] = useState(initial);
  const [now, setNow] = useState(serverNow);
  const [app, setApp] = useState(apps[0]?.id ?? "");
  /** The minutes field, kept as typed. It remembers the last number in this browser (read after the first render, so the server's HTML and the browser's agree). */
  const [minutesText, setMinutesText] = useState("15");
  useEffect(() => {
    try { const saved = localStorage.getItem(MINUTES_KEY); if (saved && /^\d+$/.test(saved)) setMinutesText(saved); } catch { /* No storage: the field starts at 15 each time. */ }
  }, []);
  const typeMinutes = (text: string) => {
    const digits = text.replace(/\D/g, "").slice(0, 4);
    setMinutesText(digits);
    try { if (digits) localStorage.setItem(MINUTES_KEY, digits); } catch { /* Not remembered. */ }
  };
  const minutes = Number(minutesText);
  const validMinutes = Number.isInteger(minutes) && minutes >= 1 && minutes <= MAX_MINUTES;
  function give(e: FormEvent) {
    e.preventDefault();
    if (app && validMinutes) void send({ action: "start", app, minutes });
  }
  const [busy, setBusy] = useState(false);
  /** What we just asked for, shown at once and dropped when the devices report it (or after a while). `endsAt` 0 means revoked. */
  const [pending, setPending] = useState<Record<string, { endsAt: number; at: number }>>({});
  const label = useCallback((id: string) => apps.find((a) => a.id === id)?.label ?? id, [apps]);

  const refresh = useCallback(async () => {
    const res = await fetch(`/api/admin/users/${userId}/timers`, { cache: "no-store" });
    if (!res.ok) return;
    const next = (await res.json()) as UserTimers;
    setData(next);
    // Drop what we showed ahead of the devices once they report the same thing, or if they never do.
    setPending((all) => {
      const reported = new Map<string, number>();
      for (const d of next.devices) for (const g of d.grants) reported.set(g.app, Math.max(reported.get(g.app) ?? 0, g.endsAt));
      const kept = Object.fromEntries(Object.entries(all).filter(([id, p]) => {
        const got = reported.get(id) ?? 0;
        const same = p.endsAt === 0 ? got === 0 : got >= p.endsAt - 5000;
        return !same && Date.now() - p.at < 20_000;
      }));
      return Object.keys(kept).length === Object.keys(all).length ? all : kept;
    });
  }, [userId]);

  useEffect(() => {
    setNow(Date.now());
    const tick = setInterval(() => setNow(Date.now()), 1000);
    const poll = setInterval(refresh, POLL_MS);
    // A saved policy reaches the device in a second or two, and the device reports back; look again soon after.
    const afterSave = () => { setTimeout(refresh, 1500); setTimeout(refresh, 4000); };
    window.addEventListener(POLICY_SAVED, afterSave);
    return () => { clearInterval(tick); clearInterval(poll); window.removeEventListener(POLICY_SAVED, afterSave); };
  }, [refresh]);

  async function send(body: { action: "start" | "extend" | "revoke"; app: string; minutes?: number }) {
    setBusy(true);
    const res = await fetch(`/api/admin/users/${userId}/grants`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
    setBusy(false);
    if (res.ok) {
      const { sent } = (await res.json()) as { sent: { online: boolean }[] };
      const offline = sent.filter((s) => !s.online).length;
      toast(offline ? `Sent to ${sent.length - offline} online, ${offline} offline (they get it only if they reconnect within 2 minutes).` : `Sent to ${sent.length} ${sent.length === 1 ? "device" : "devices"}.`);
      // Show it now. The device reports back after it has acted, and then these are dropped.
      const current = grants.get(body.app) ?? 0;
      const endsAt = body.action === "revoke" ? 0 : body.action === "extend" ? Math.max(current, Date.now()) + (body.minutes ?? 0) * 60_000 : Date.now() + (body.minutes ?? 0) * 60_000;
      setPending((all) => ({ ...all, [body.app]: { endsAt, at: Date.now() } }));
      setTimeout(refresh, 1500);
      setTimeout(refresh, 4000);
    } else {
      toast((await res.json().catch(() => null))?.message ?? "Could not send the command.");
    }
  }

  // One row per app: the latest end among the devices.
  const grants = new Map<string, number>();
  for (const d of data.devices) for (const g of d.grants) grants.set(g.app, Math.max(grants.get(g.app) ?? 0, g.endsAt));
  for (const [id, p] of Object.entries(pending)) { if (p.endsAt === 0) grants.delete(id); else grants.set(id, p.endsAt); }
  const running = [...grants].filter(([, endsAt]) => endsAt > now).sort((a, b) => a[1] - b[1]);
  const grantedNow = new Set(running.map(([id]) => id));

  const labels = useMemo(() => Object.fromEntries(apps.map((a) => [a.id, a.label])), [apps]);
  /** Today's row in the usage list: time against the limit, what of it was granted, and the meter. */
  function todayRow(id: string, ms: number) {
    const limit = limits[id];
    // Time used under a grant is shown apart from the rest when it counts towards the limit; the bar grows past the limit to hold it.
    const granted = grantsCount ? Math.min(ms, data.grantedMs?.[id] ?? 0) : 0;
    const normal = ms - granted;
    const out = limit !== undefined && ms >= limit * MIN && !grantedNow.has(id);
    return {
      text: <>{span(normal)}{granted >= 1000 && <> + {span(granted)} granted</>}{limit !== undefined && <> of {limit} min</>}{out && <span className="chip theme">Out of time</span>}</>,
      extra: limit !== undefined && <Meter normal={normal} granted={granted} limit={limit * MIN} extra={Math.max(0, (grants.get(id) ?? 0) - now)} label={`${label(id)} used`} />,
    };
  }
  const reported = data.devices.length > 0;

  return (
    <section className="card timers-card">
      <div className="timers-section">
        <h3>Give extra time</h3>
        {running.map(([id, endsAt]) => (
          <div className="running-block" key={id}>
            <strong>{label(id)} allowed · {span(endsAt - now)} left</strong>
            <div className="card-actions">
              {[5, 15].map((m) => <button key={m} type="button" className="secondary" disabled={busy} aria-label={`${m} more minutes of ${label(id)}`} onClick={() => send({ action: "extend", app: id, minutes: m })}>+{m} min</button>)}
              <button type="button" className="danger" disabled={busy} aria-label={`End the extra time for ${label(id)}`} onClick={() => send({ action: "revoke", app: id })}>End</button>
            </div>
          </div>
        ))}
        {!canGrant ? (
          <p className="muted">None of this User&apos;s devices report timed grants yet. Update the Guard on them.</p>
        ) : apps.length === 0 ? (
          <EmptyState inline title="No apps yet.">They appear here after a paired device syncs.</EmptyState>
        ) : (
          <form className="grant-form" onSubmit={give}>
            <Dropdown variant="outlined" label="App to grant" value={app} onChange={setApp} options={apps.map((a) => ({ value: a.id, label: a.label }))} />
            <label className="field narrow"><input inputMode="numeric" value={minutesText} onChange={(e) => typeMinutes(e.target.value)} placeholder=" " autoComplete="off" aria-label="Minutes to give" /><span>Minutes</span></label>
            <button disabled={busy || !app || !validMinutes}>Give</button>
            {!validMinutes && <small className="why">Enter 1 to {MAX_MINUTES} minutes.</small>}
          </form>
        )}
        <small className="muted">The app works for that long whatever blocks it, then closes at once. It goes to all of {`this User's`} devices.</small>
      </div>

      <div className="timers-section">
        <h3>Timeout</h3>
        {timeout}
      </div>

      <div className="timers-section">
        <h3>Usage</h3>
        <small className="muted"><UsageNote missing={noUsage} /></small>
        {!reported && history.days.every((d) => Object.keys(d.apps).length === 0) ? <p className="muted">No device has reported usage yet.</p> : (
          <UsageChart userId={userId} initial={history} labels={labels} limits={limits} live={{ day: data.day, usageMs: data.usageMs }} today={todayRow} />
        )}
        {data.devices.length > 0 && <small className="muted">Counted across {data.devices.length} {data.devices.length === 1 ? "device" : "devices"}. Hours and past days come from the logs, a few minutes behind.</small>}
      </div>
    </section>
  );
}
