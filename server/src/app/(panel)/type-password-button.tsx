"use client";
import { useState } from "react";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";

const WHY: Record<string, string> = {
  no_password: "Save the family account password in Settings first.",
  not_docked: "The tablet has to be in a Dock that is online and up to date.",
  dock_offline: "The Dock is offline.",
};

/** Types the family account password, over ADB through the Dock, into whatever field is focused on the tablet. */
export function TypePasswordButton({ deviceId, name }: { deviceId: string; name: string }) {
  const toast = useToast();
  const [busy, setBusy] = useState(false);

  async function type() {
    setBusy(true);
    const res = await fetch(`/api/admin/devices/${deviceId}/type-password`, { method: "POST" }).catch(() => null);
    if (!res?.ok) {
      setBusy(false);
      const { error } = (await res?.json().catch(() => ({}))) as { error?: string };
      return toast((error && WHY[error]) || "Could not ask the Dock to type the password.");
    }
    const { commandId, dockId } = (await res.json()) as { commandId: string; dockId: string };
    // Follow it until the Dock answers, for up to the 2 minutes the command lives.
    for (let i = 0; i < 90; i++) {
      await new Promise((r) => setTimeout(r, 1000));
      const list = await fetch(`/api/admin/docks/${dockId}/commands`, { cache: "no-store" }).catch(() => null);
      if (!list?.ok) continue;
      const c = ((await list.json()) as { commands: { id: string; status: string; detail: string | null }[] }).commands.find((x) => x.id === commandId);
      if (!c || c.status === "pending") continue;
      setBusy(false);
      return toast(c.status === "done" ? `Typed the password on ${name}.` : c.detail ?? "The Dock could not type the password.");
    }
    setBusy(false);
    toast("The Dock did not answer in time.");
  }

  return (
    <button className="secondary" disabled={busy} onClick={type} title="Tap into the password field on the tablet first">
      {busy ? <span className="loader" /> : <Icon name="keyboard" />}Type password
    </button>
  );
}
