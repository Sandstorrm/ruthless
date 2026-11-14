"use client";
import { useRouter } from "next/navigation";
import { Fragment, useState } from "react";
import { LocalTime } from "@/app/local-time";
import { useToast } from "@/app/toast";
import type { DeviceCard } from "@/lib/panel";
import { AutoRefresh } from "./auto-refresh";
import type { SignInState } from "./device-dialog";
import { DeviceRow } from "./device-row";
import { DockingChoice } from "./docking-choice";

export interface DockingDevice {
  /** The device as every list shows it: the card is the same component, with the docking choice beside it. */
  card: DeviceCard;
  dockedSince: number | null;
  /** Newest first. */
  checks: { ruleId: string; deadlineAt: number; result: "docked" | "missed" | "not_checked" }[];
  penalties: { id: string; day: string; type: "subtract_time" | "restricted_day"; minutes?: number }[];
}

export interface DockingSection {
  devices: DockingDevice[];
  canDock: boolean;
  signIn: SignInState;
}

const RESULT = { docked: "Docked in time", missed: "Not docked in time", not_checked: "Not checked" } as const;

/**
 * Where each of a User's devices stands with the docking rule, shown in the policy editor under the rule while it is on. Each
 * device is an item of the subsection's list: the usual device card (with a line for docked now and how the last deadline went)
 * and, beside it and not inside it, its Default / Exempt choice. Below it are the penalties in force, with a way to take them back.
 */
export function DockingCard({ devices, canDock, signIn }: DockingSection) {
  const router = useRouter();
  const toast = useToast();
  const [busy, setBusy] = useState<string | null>(null);

  async function cancel(d: DockingDevice, id: string) {
    setBusy(id);
    const res = await fetch(`/api/admin/penalties/${id}`, { method: "DELETE" });
    setBusy(null);
    if (!res.ok) return toast("Could not take the penalty back.");
    toast(`Penalty for ${d.card.name} taken back.`);
    router.refresh();
  }

  return (
    <div className="docking-card">
      <AutoRefresh everyMs={10000} />
      {!canDock && <p className="muted">No device of this User reports the docking capability yet. Update its Guard.</p>}
      {devices.length === 0 && <p className="muted">No devices yet.</p>}
      {devices.map((d) => {
        const last = d.checks[0];
        return (
          <Fragment key={d.card.id}>
            <div className="docking-item">
              <DeviceRow
                device={d.card} signIn={signIn}
                notes={
                  <span className="meta">
                    {d.dockedSince !== null ? <>Docked since <LocalTime ts={d.dockedSince} /></> : "Not docked"}
                    {last && <> · Last deadline: {RESULT[last.result]} (<LocalTime ts={last.deadlineAt} />)</>}
                  </span>
                }
              />
              <DockingChoice deviceId={d.card.id} name={d.card.name} enabled={d.card.dockingEnabled} />
            </div>
            {d.penalties.map((p) => (
              <div key={p.id} className="timer-row">
                <div>
                  <strong>{p.type === "restricted_day" ? "Restricted day" : `${p.minutes} min off every limit`} for {d.card.name}</strong>
                  <small className="muted">Applies on the day that starts {p.day}</small>
                </div>
                <button type="button" className="secondary" disabled={busy === p.id} onClick={() => cancel(d, p.id)}>Take back</button>
              </div>
            ))}
          </Fragment>
        );
      })}
    </div>
  );
}
