"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ConfirmDialog } from "@/app/confirm-dialog";
import { useToast } from "@/app/toast";

/** "Remove now" for a Dock that was asked to remove itself: stops waiting for it and revokes it. For a Dock that is off, gone or never coming back. */
export function ForgetDockButton({ dockId, name }: { dockId: string; name: string }) {
  const router = useRouter();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);

  async function forget() {
    setBusy(true);
    const res = await fetch(`/api/admin/docks/${dockId}`, { method: "DELETE" }).catch(() => null);
    setBusy(false);
    setOpen(false);
    toast(res?.ok ? `${name} was removed.` : "Could not remove the Dock.");
    router.refresh();
  }

  return (
    <>
      <button type="button" className="danger" onClick={() => setOpen(true)}>Remove now</button>
      <ConfirmDialog open={open} title={`Remove ${name} now?`} confirmLabel="Remove now" busy={busy} onConfirm={forget} onCancel={() => setOpen(false)}>
        <p>The Server stops waiting for this Dock and revokes it at once. Its token stops working.</p>
        <p className="muted">If the Dock is still running it stays installed on its computer. Remove it there with <code>sudo ruthless-dock-uninstall</code>.</p>
      </ConfirmDialog>
    </>
  );
}
