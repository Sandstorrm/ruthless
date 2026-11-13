"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { useToast } from "@/app/toast";

/** Dismisses the log chain problems of a User (or of whatever the Logs filter shows). They stay on the record. */
export function DismissFlagsButton({ userId, deviceId, label = "Dismiss" }: { userId?: string; deviceId?: string; label?: string }) {
  const router = useRouter();
  const toast = useToast();
  const [busy, setBusy] = useState(false);

  async function dismiss() {
    setBusy(true);
    const res = await fetch("/api/admin/logs/flags/dismiss", {
      method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ ...(userId && { userId }), ...(deviceId && { deviceId }) }),
    }).catch(() => null);
    setBusy(false);
    if (!res?.ok) return toast("Could not dismiss.");
    const { dismissed } = (await res.json()) as { dismissed: number };
    toast(dismissed === 1 ? "Dismissed 1 problem." : `Dismissed ${dismissed} problems.`);
    router.refresh();
  }

  return <button type="button" className="secondary" disabled={busy} onClick={dismiss}>{label}</button>;
}
