"use client";
import { useState } from "react";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";
import { versionName } from "@/lib/version-name";

const WHY: Record<string, string> = {
  offline: "The device is offline. It updates when it reconnects, or from a Dock.",
  up_to_date: "Already up to date.",
  no_apk: "The Server has no Guard APK to hand out.",
};

/** Pushes the hosted Guard APK to one device now. The Server also does this by itself every minute. What happens is said in a toast, offline included. */
export function UpdateGuardButton({ deviceId, name, version }: { deviceId: string; name: string; version: number }) {
  const toast = useToast();
  const say = (message: string) => toast(message);
  const [busy, setBusy] = useState(false);

  async function update() {
    setBusy(true);
    const res = await fetch(`/api/admin/devices/${deviceId}/update`, { method: "POST" }).catch(() => null);
    if (!res?.ok) {
      setBusy(false);
      const { error } = (await res?.json().catch(() => ({}))) as { error?: string };
      return say((error && WHY[error]) || "Could not ask the device to update.");
    }
    const { commandId } = (await res.json()) as { commandId: string };
    // The Guard acks as soon as the file is checked, then installs; follow that ack for a minute.
    for (let i = 0; i < 60; i++) {
      await new Promise((r) => setTimeout(r, 1000));
      const list = await fetch(`/api/admin/devices/${deviceId}/commands`, { cache: "no-store" }).catch(() => null);
      if (!list?.ok) continue;
      const c = ((await list.json()) as { commands: { id: string; status: string; detail: string | null }[] }).commands.find((x) => x.id === commandId);
      if (!c || c.status === "pending") continue;
      setBusy(false);
      return say(c.status === "done" ? `${name} is installing Guard v${versionName(version)}.` : c.detail ?? `${name} did not update.`);
    }
    setBusy(false);
    say(`${name} did not answer in time.`);
  }

  return (
    <button className="secondary" disabled={busy} onClick={update}>
      {busy ? <span className="loader" /> : <Icon name="download" />}Update
    </button>
  );
}
