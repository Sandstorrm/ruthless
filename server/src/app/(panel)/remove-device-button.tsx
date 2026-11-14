"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ConfirmDialog } from "@/app/confirm-dialog";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";

/** Asks a device to remove its Guard. `label` makes it a text button (in the device dialog) instead of the bare icon. What happens next depends on whether it is online, and the dialog says which. */
export function RemoveDeviceButton({ deviceId, name, online, label }: { deviceId: string; name: string; online: boolean; label?: string }) {
  const router = useRouter();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);

  async function remove() {
    setBusy(true);
    const res = await fetch(`/api/admin/devices/${deviceId}/remove`, { method: "POST" });
    setBusy(false);
    setOpen(false);
    if (res.ok) {
      toast(online ? `${name} is removing its Guard.` : `${name} is offline. It has 24 hours to reconnect and remove its Guard.`);
      router.refresh();
    } else {
      toast("Could not ask the device to remove itself.");
    }
  }

  return (
    <>
      {label
        ? <button type="button" className="danger" onClick={() => setOpen(true)}><Icon name="unlink" />{label}</button>
        : <button className="icon-btn" aria-label={`Remove ${name}`} title="Remove this device" onClick={() => setOpen(true)}><Icon name="unlink" /></button>}
      <ConfirmDialog open={open} title={`Remove ${name}?`} confirmLabel="Remove" busy={busy} onConfirm={remove} onCancel={() => setOpen(false)}>
        {online ? (
          <p>The Guard uninstalls itself now: it unblocks every app, gives up control of the tablet and asks the person holding it to confirm the uninstall. The device then leaves this User. Its logs stay.</p>
        ) : (
          <>
            <p>This device is offline. If it reconnects within 24 hours it removes its Guard as above. If it does not, the server forgets it after 24 hours and it leaves this User. Its logs stay either way.</p>
            <p className="muted">A tablet that was already removed on the device itself is forgotten the same way.</p>
          </>
        )}
      </ConfirmDialog>
    </>
  );
}
