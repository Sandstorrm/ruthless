"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { SwitchRow } from "@/app/controls";
import { LocalTime } from "@/app/local-time";
import { useToast } from "@/app/toast";
import { AutoRefresh } from "./auto-refresh";

export interface DockingDevice {
  id: string;
  name: string;
  enabled: boolean;
  dockedSince: number | null;
  /** Newest first. */
  checks: { ruleId: string; deadlineAt: number; result: "docked" | "missed" | "not_checked" }[];
  penalties: { id: string; day: string; type: "subtract_time" | "restricted_day"; minutes?: number }[];
}

const RESULT = { docked: "Docked in time", missed: "Not docked in time", not_checked: "Not checked" } as const;

/** Where each of a User's devices stands with the docking rule: docked now, how the last deadline went, and the penalties in force. */
export function DockingCard({ devices, ruleOn, canDock }: { devices: DockingDevice[]; ruleOn: boolean; canDock: boolean }) {
  const router = useRouter();
  const toast = useToast();
  const [busy, setBusy] = useState<string | null>(null);

  async function setEnabled(d: DockingDevice, enabled: boolean) {
    setBusy(d.id);
    const res = await fetch(`/api/admin/devices/${d.id}/docking`, { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ enabled }) });
    setBusy(null);
    if (!res.ok) return toast("Could not save.");
    toast(enabled ? `The docking rule applies to ${d.name} again.` : `${d.name} is left out of the docking rule.`);
    router.refresh();
  }

  async function cancel(d: DockingDevice, id: string) {
    setBusy(id);
    const res = await fetch(`/api/admin/penalties/${id}`, { method: "DELETE" });
    setBusy(null);
    if (!res.ok) return toast("Could not take the penalty back.");
    toast(`Penalty for ${d.name} taken back.`);
    router.refresh();
  }

  return (
    <section className="card docking-card">
      <AutoRefresh everyMs={10000} />
      {!ruleOn && <p className="muted">No docking rule is on for this User. Set one in the policy below; until then nothing is checked.</p>}
      {!canDock && <p className="muted">No device of this User reports the docking capability yet. Update its Guard.</p>}
      {devices.length === 0 && <p className="muted">No devices yet.</p>}
      {devices.map((d) => {
        const last = d.checks[0];
        return (
          <div key={d.id} className="docking-device">
            <div className="timer-row">
              <div>
                <strong>{d.name}</strong>
                <small className="muted">
                  {d.dockedSince !== null ? <>Docked since <LocalTime ts={d.dockedSince} /></> : "Not docked"}
                  {last && <> · Last deadline: {RESULT[last.result]} (<LocalTime ts={last.deadlineAt} />)</>}
                </small>
              </div>
            </div>
            <SwitchRow label="Docking rule applies" hint="Switch off for a phone, or a device that is travelling." checked={d.enabled} disabled={busy === d.id} onChange={(on) => setEnabled(d, on)} />
            {d.penalties.map((p) => (
              <div key={p.id} className="timer-row">
                <div>
                  <strong>{p.type === "restricted_day" ? "Restricted day" : `${p.minutes} min off every limit`}</strong>
                  <small className="muted">Applies on the day that starts {p.day}</small>
                </div>
                <button type="button" className="secondary" disabled={busy === p.id} onClick={() => cancel(d, p.id)}>Take back</button>
              </div>
            ))}
          </div>
        );
      })}
    </section>
  );
}
