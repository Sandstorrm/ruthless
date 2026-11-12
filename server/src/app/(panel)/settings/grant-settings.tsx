"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { SwitchRow } from "@/app/controls";
import { useToast } from "@/app/toast";

/** Whether time used under a timed grant counts towards a daily limit. On by default. */
export function GrantSettings({ count }: { count: boolean }) {
  const router = useRouter();
  const toast = useToast();
  const [value, setValue] = useState(count);
  const [busy, setBusy] = useState(false);

  async function change(next: boolean) {
    setValue(next);
    setBusy(true);
    const res = await fetch("/api/admin/settings/grants", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ countTowardsLimits: next }) });
    setBusy(false);
    if (!res.ok) {
      setValue(!next);
      return toast("Could not save.");
    }
    toast(next ? "Time used under a grant now counts towards daily limits." : "Time used under a grant no longer counts towards daily limits.");
    router.refresh();
  }

  return (
    <div className="card">
      <SwitchRow
        label="Time used under a grant counts towards daily limits"
        hint="On: an app that is used while it has a timed grant also uses up its daily limit. Off: a grant is extra time outside the rules, and the limit does not see it. A grant runs for its full time from the moment it is given, whether or not the app is open."
        checked={value}
        disabled={busy}
        onChange={change}
      />
    </div>
  );
}
