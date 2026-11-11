"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";
import { ConfirmDialog } from "@/app/confirm-dialog";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";

export function DeleteUserButton({ userId, name, devices }: { userId: string; name: string; devices: number }) {
  const router = useRouter();
  const toast = useToast();
  const [open, setOpen] = useState(false);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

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
      setError("Could not delete the User.");
    }
  }

  return (
    <div className="card-actions">
      <button className="danger" onClick={() => setOpen(true)}><Icon name="trash" />Delete {name}</button>
      {error && <span className="error" role="alert">{error}</span>}
      <ConfirmDialog open={open} title={`Delete ${name}?`} confirmLabel="Delete" busy={busy} onConfirm={remove} onCancel={() => setOpen(false)}>
        <p>This deletes {name}, their devices, logs and policy. It cannot be undone.</p>
        {devices > 0 && <p className="muted">{devices === 1 ? "Their device keeps" : "Their devices keep"} enforcing the last policy but can no longer sync.</p>}
      </ConfirmDialog>
    </div>
  );
}
