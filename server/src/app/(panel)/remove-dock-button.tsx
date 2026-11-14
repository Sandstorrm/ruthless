"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ConfirmDialog } from "@/app/confirm-dialog";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";

const WHY: Record<string, string> = {
  too_old: "This Dock is too old to remove itself. Revoke it instead.",
  already_requested: "It is already being removed.",
};

/**
 * Removes a Dock the way a device's unlink does: the Dock uninstalls itself from its computer, then the Server forgets it.
 * A Dock too old to know how (before version 65) can only be revoked, and its program stays on its computer.
 */
export function RemoveDockButton({ dockId, name, online, canSelfManage }: { dockId: string; name: string; online: boolean; canSelfManage: boolean }) {
  const router = useRouter();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);

  async function remove() {
    setBusy(true);
    const res = await fetch(`/api/admin/docks/${dockId}${canSelfManage ? "/remove" : ""}`, { method: canSelfManage ? "POST" : "DELETE" }).catch(() => null);
    if (!res?.ok) {
      setBusy(false);
      setOpen(false);
      const { error } = (await res?.json().catch(() => ({}))) as { error?: string };
      return toast((error && WHY[error]) || (canSelfManage ? "Could not ask the Dock to remove itself." : "Could not revoke the Dock."));
    }
    setOpen(false);
    router.refresh();
    if (!canSelfManage) {
      setBusy(false);
      return toast(`${name} revoked.`);
    }
    // The panel can still call a Dock online for a few minutes after its connection drops; the Server knows whether it is connected now.
    const { commandId, online: connected } = (await res.json()) as { commandId: string; online: boolean };
    if (!connected) {
      setBusy(false);
      return toast(`${name} is offline. It has 24 hours to reconnect and remove itself.`);
    }
    // The Dock answers before it goes, and the Server forgets it at that moment; a failure shows here and the Dock stays.
    for (let i = 0; i < 60; i++) {
      await new Promise((r) => setTimeout(r, 1000));
      const list = await fetch(`/api/admin/docks/${dockId}/commands`, { cache: "no-store" }).catch(() => null);
      if (!list?.ok) continue;
      const c = ((await list.json()) as { commands: { id: string; status: string; detail: string | null }[] }).commands.find((x) => x.id === commandId);
      if (!c || c.status === "pending") continue;
      setBusy(false);
      router.refresh();
      return toast(c.status === "done" ? `${name} is removing itself from its computer.` : c.detail ?? `${name} could not remove itself.`);
    }
    setBusy(false);
    toast(`${name} did not answer in time. It is still waiting for it.`);
  }

  return (
    <>
      <button className="icon-btn" aria-label={`${canSelfManage ? "Remove" : "Revoke"} ${name}`} title={canSelfManage ? "Remove this Dock and uninstall it" : "Revoke this Dock"} onClick={() => setOpen(true)}><Icon name="unlink" /></button>
      <ConfirmDialog open={open} title={`${canSelfManage ? "Remove" : "Revoke"} ${name}?`} confirmLabel={canSelfManage ? "Remove" : "Revoke"} busy={busy} onConfirm={remove} onCancel={() => setOpen(false)}>
        {!canSelfManage ? (
          <>
            <p>Its token stops working at once and it stops reporting tablets. A Dock can install apps on tablets over ADB, so revoke one you no longer trust.</p>
            <p className="muted">This Dock is too old to uninstall itself, so its program stays on its computer. To remove it there, run <code>sudo systemctl disable --now ruthless-dock</code>. Update it once by hand and the panel can do this next time.</p>
          </>
        ) : online ? (
          <p>The Dock uninstalls itself from its computer now: it stops, removes its service and its files, and this panel forgets it. Tablets it set up keep their Guards. To use that computer again, add it as a new Dock.</p>
        ) : (
          <>
            <p>This Dock is offline. If it reconnects within 24 hours it uninstalls itself as above. If it does not, the Server forgets it after 24 hours, but its program stays on its computer.</p>
            <p className="muted">On the Dock&apos;s computer you can remove it yourself any time with <code>sudo ruthless-dock-uninstall</code>.</p>
          </>
        )}
      </ConfirmDialog>
    </>
  );
}
