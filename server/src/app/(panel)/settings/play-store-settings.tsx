"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { SwitchRow } from "@/app/controls";
import { DockLink } from "@/app/dock-link";
import { useToast } from "@/app/toast";

/** Whether the Play Store is let through while a tablet is docked with its screen off, so it can auto-update apps. On by default. */
export function PlayStoreSettings({ whileDocked }: { whileDocked: boolean }) {
  const router = useRouter();
  const toast = useToast();
  const [value, setValue] = useState(whileDocked);
  const [busy, setBusy] = useState(false);

  async function change(next: boolean) {
    setValue(next);
    setBusy(true);
    const res = await fetch("/api/admin/settings/play-store", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ whileDocked: next }) });
    setBusy(false);
    if (!res.ok) {
      setValue(!next);
      return toast("Could not save.");
    }
    toast(next ? "The Play Store can now auto-update apps while a device is docked." : "The Play Store follows the app lists while a device is docked.");
    router.refresh();
  }

  return (
    <div className="card">
      <SwitchRow
        label="Play Store auto-updates while docked"
        hint={<><DockLink>Needs a Dock.</DockLink> On: while a device is docked with its screen off, the Play Store is available even if the app lists block it, so it can auto-update apps overnight. It is blocked again when the screen turns on, so nobody can open it. Off: it follows the app lists.</>}
        checked={value}
        disabled={busy}
        onChange={change}
      />
    </div>
  );
}
