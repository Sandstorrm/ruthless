"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ConfirmDialog } from "@/app/confirm-dialog";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";

/**
 * Deletes a User. A User with devices cannot be deleted: deleting would take their devices away from the Server, so each
 * Guard would keep enforcing its last policy with no way to be removed from the panel. Their devices are removed first
 * (open a device, choose Remove), which uninstalls each Guard and keeps its logs.
 */
export function DeleteUserButton({ userId, name, devices }: { userId: string; name: string; devices: number }) {
  const router = useRouter();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");
  const blocked = devices > 0;

  async function remove() {
    setBusy(true);
    const res = await fetch(`/api/admin/users/${userId}`, { method: "DELETE" });
    if (res.ok) {
      toast(`Deleted ${name}.`);
      router.replace("/");
      router.refresh();
    } else {
      setBusy(false);
      setOpen(false);
      setError(res.status === 409 ? `${name} has devices again. Remove them first.` : "Could not delete the User.");
      if (res.status === 409) router.refresh();
    }
  }

  return (
    <div className="card-actions">
      <button className="danger" disabled={blocked} onClick={() => setOpen(true)}><Icon name="trash" />Delete {name}</button>
      {blocked && <span className="muted">Remove {devices === 1 ? "their device" : `their ${devices} devices`} first: open {devices === 1 ? "it" : "one"} above and choose Remove.</span>}
      {error && <span className="error" role="alert">{error}</span>}
      <ConfirmDialog open={open} title={`Delete ${name}?`} confirmLabel="Delete" busy={busy} onConfirm={remove} onCancel={() => setOpen(false)}>
        <p>This deletes {name}, their logs and their policy. It cannot be undone.</p>
      </ConfirmDialog>
    </div>
  );
}
