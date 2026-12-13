"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { Segmented } from "@/app/controls";
import { useToast } from "@/app/toast";
import { HEARTBEAT_DEFAULT_MS, HEARTBEAT_MAX_MS, HEARTBEAT_MIN_MS } from "@/lib/heartbeat-limits";

type Unit = "seconds" | "minutes";
const UNIT_MS: Record<Unit, number> = { seconds: 1000, minutes: 60_000 };

/** The interval as a whole number of the largest unit that divides it. */
function split(ms: number): { amount: number; unit: Unit } {
  return ms % UNIT_MS.minutes === 0 ? { amount: ms / UNIT_MS.minutes, unit: "minutes" } : { amount: Math.round(ms / UNIT_MS.seconds), unit: "seconds" };
}

/** How often Guards tell the Server they are alive, from 1 second to 1 hour. Every Guard gets the new value within a few seconds when online. */
export function HeartbeatSettings({ savedMs }: { savedMs: number }) {
  const router = useRouter();
  const toast = useToast();
  const start = split(savedMs);
  const [amount, setAmount] = useState(String(start.amount));
  const [unit, setUnit] = useState<Unit>(start.unit);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);

  const ms = Math.round(Number(amount) * UNIT_MS[unit]);
  const valid = Number.isFinite(ms) && ms >= HEARTBEAT_MIN_MS && ms <= HEARTBEAT_MAX_MS;

  async function save(value: number) {
    setBusy(true);
    const res = await fetch("/api/admin/settings/heartbeat", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ intervalMs: value }) });
    setBusy(false);
    if (!res.ok) return setMessage("Could not save.");
    const next = split(value);
    setAmount(String(next.amount));
    setUnit(next.unit);
    setMessage("");
    toast("Heartbeat interval saved. Online devices pick it up now; offline ones at their next sync.");
    router.refresh();
  }

  function submit(e: FormEvent) {
    e.preventDefault();
    if (!valid) return setMessage("Pick a time from 1 second to 1 hour.");
    void save(ms);
  }

  return (
    <form className="card" onSubmit={submit}>
      <div className="setting">
        <div>
          <strong>Heartbeat</strong>
          <small>How often each Guard tells the Server it is alive, with its battery. It is not written to the logs. A short interval makes the panel's Online status and battery fresher but sends more requests; a device counts as offline after 2.5 intervals without one (never less than 11 minutes).</small>
        </div>
      </div>
      <div className="inline-fields">
        <label className="field narrow">
          <input type="number" min={1} max={3600} step={1} value={amount} onChange={(e) => { setAmount(e.target.value); setMessage(""); }} placeholder=" " inputMode="numeric" />
          <span>Every</span>
        </label>
        <Segmented compact name="heartbeat-unit" label="Unit" value={unit} onChange={(u) => { setUnit(u); setMessage(""); }} options={[
          { value: "seconds", label: "Seconds" },
          { value: "minutes", label: "Minutes" },
        ]} />
      </div>
      {message && <small className="error" role="alert">{message}</small>}
      {!valid && <small className="why">Pick a time from 1 second to 1 hour.</small>}
      <div className="card-actions">
        <button type="button" className="secondary" disabled={busy || savedMs === HEARTBEAT_DEFAULT_MS} onClick={() => void save(HEARTBEAT_DEFAULT_MS)}>Reset to 5 minutes</button>
        <span className="grow" />
        <button disabled={busy || !valid || ms === savedMs}>{busy && <span className="loader" />}Save</button>
      </div>
    </form>
  );
}
