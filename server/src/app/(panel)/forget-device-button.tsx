"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ConfirmDialog } from "@/app/confirm-dialog";
import { useToast } from "@/app/toast";

/** "Remove now" for a device whose removal is pending: stops waiting for it, for a tablet that was wiped, lost or will never reconnect. */
export function ForgetDeviceButton({ deviceId, name }: { deviceId: string; name: string }) {
  const router = useRouter();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);

  async function forget() {
    setBusy(true);
    const res = await fetch(`/api/admin/devices/${deviceId}/forget`, { method: "POST" });
    setBusy(false);
    setOpen(false);
    if (res.ok) {
      toast(`${name} was removed.`);
      router.refresh();
    } else {
      toast("Could not remove the device.");
    }
  }

  return (
    <>
      <button type="button" className="danger" onClick={() => setOpen(true)}>Remove now</button>
      <ConfirmDialog open={open} title={`Remove ${name} now?`} confirmLabel="Remove now" busy={busy} onConfirm={forget} onCancel={() => setOpen(false)}>
        <p>The server stops waiting for this device and forgets it at once. It leaves this User and its token stops working. Its logs stay.</p>
        <p className="muted">If the tablet is still running and reconnects later it can no longer remove its Guard itself, so it keeps enforcing the last policy it got. Use this for a tablet that was wiped, lost or is never coming back.</p>
      </ConfirmDialog>
    </>
  );
}
