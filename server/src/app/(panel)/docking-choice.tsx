"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { Segmented } from "@/app/controls";
import { useToast } from "@/app/toast";

/**
 * Whether the docking rule applies to one device: Default (it does) or Exempt (left out, for a phone or a device that is
 * travelling). It sits on the device's card, while the User's docking rule is on, and applies at once: it belongs to the device,
 * not to the policy draft.
 */
export function DockingChoice({ deviceId, name, enabled }: { deviceId: string; name: string; enabled: boolean }) {
  const router = useRouter();
  const toast = useToast();
  const [busy, setBusy] = useState(false);

  async function choose(next: "default" | "exempt") {
    setBusy(true);
    const res = await fetch(`/api/admin/devices/${deviceId}/docking`, { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ enabled: next === "default" }) }).catch(() => null);
    setBusy(false);
    if (!res?.ok) return toast("Could not save.");
    toast(next === "default" ? `The docking rule applies to ${name}.` : `${name} is exempt from the docking rule.`);
    router.refresh();
  }

  return (
    <span className="docking-choice">
      <small>Docking</small>
      <Segmented compact name={`docking-${deviceId}`} label={`Docking rule for ${name}`} value={enabled ? "default" : "exempt"} onChange={choose} options={[
        { value: "default", label: "Default", disabled: busy },
        { value: "exempt", label: "Exempt", disabled: busy },
      ]} />
    </span>
  );
}
