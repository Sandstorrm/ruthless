"use client";
import { useState } from "react";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";
import { versionName } from "@/lib/version-name";

const WHY: Record<string, string> = {
  offline: "The Dock is offline. It updates by itself when it reconnects.",
  up_to_date: "Already up to date.",
  too_old: "This Dock is too old to update itself. Update it once by hand.",
  removing: "This Dock is being removed.",
  no_bundle: "This Server has no Dock program to hand out.",
};

/** Asks one online Dock to fetch the Dock program this Server hosts and restart on it. The Server also does this by itself every minute. */
export function UpdateDockButton({ dockId, name, version }: { dockId: string; name: string; version: number }) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);

  async function update() {
    setBusy(true);
    const res = await fetch(`/api/admin/docks/${dockId}/update`, { method: "POST" }).catch(() => null);
    if (!res?.ok) {
      setBusy(false);
      const { error } = (await res?.json().catch(() => ({}))) as { error?: string };
      return toast((error && WHY[error]) || "Could not ask the Dock to update.");
    }
    const { commandId } = (await res.json()) as { commandId: string };
    // The Dock downloads and checks the file, then acks, then restarts; follow the ack for a minute and a half.
    for (let i = 0; i < 90; i++) {
      await new Promise((r) => setTimeout(r, 1000));
      const list = await fetch(`/api/admin/docks/${dockId}/commands`, { cache: "no-store" }).catch(() => null);
      if (!list?.ok) continue;
      const c = ((await list.json()) as { commands: { id: string; status: string; detail: string | null }[] }).commands.find((x) => x.id === commandId);
      if (!c || c.status === "pending") continue;
      setBusy(false);
      return toast(c.status === "done" ? `${name} is restarting on Dock v${versionName(version)}.` : c.detail ?? `${name} did not update.`);
    }
    setBusy(false);
    toast(`${name} did not answer in time.`);
  }

  return (
    <button className="secondary" disabled={busy} onClick={update}>
      {busy ? <span className="loader" /> : <Icon name="download" />}Update
    </button>
  );
}
