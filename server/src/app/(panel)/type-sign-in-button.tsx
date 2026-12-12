"use client";
import { useState } from "react";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";

const WHY: Record<string, string> = {
  disabled: "Quick sign in is off. Switch it on under Settings first.",
  nothing_saved: "Save it under Settings > Quick sign in first.",
  not_docked: "The device has to be in a Dock that is online and up to date.",
  dock_offline: "The Dock is offline.",
};

const KINDS = {
  email: { label: "Type email", busy: "email", done: "Typed the email", field: "email field", icon: "mail" },
  password: { label: "Type password", busy: "password", done: "Typed the password", field: "password field", icon: "keyboard" },
} as const;

/**
 * Types the Quick sign in email or password, over ADB through the Dock, into whatever field is focused on the tablet.
 * `onResult` gets the outcome (the Live dialog shows it inside itself, since a toast would sit behind a modal); without it a toast is used.
 */
export function TypeSignInButton({ deviceId, name, kind, onResult }: { deviceId: string; name: string; kind: "email" | "password"; onResult?: (message: string, ok: boolean) => void }) {
  const toast = useToast();
  const say = (message: string, ok = false) => (onResult ? onResult(message, ok) : toast(message));
  const [busy, setBusy] = useState(false);
  const k = KINDS[kind];

  async function type() {
    setBusy(true);
    const res = await fetch(`/api/admin/devices/${deviceId}/type-${kind}`, { method: "POST" }).catch(() => null);
    if (!res?.ok) {
      setBusy(false);
      const { error } = (await res?.json().catch(() => ({}))) as { error?: string };
      return say((error && WHY[error]) || `Could not ask the Dock to type the ${k.busy}.`);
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
      return say(c.status === "done" ? `${k.done} on ${name}.` : c.detail ?? `The Dock could not type the ${k.busy}.`, c.status === "done");
    }
    setBusy(false);
    say("The Dock did not answer in time.");
  }

  return (
    <button className="secondary" disabled={busy} onClick={type} title={`Tap into the ${k.field} on the device first`}>
      {busy ? <span className="loader" /> : <Icon name={k.icon} />}{k.label}
    </button>
  );
}
