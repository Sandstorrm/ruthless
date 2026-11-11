"use client";
import { useRouter } from "next/navigation";
import { useState } from "react";

export function DeleteUserButton({ userId, name, devices }: { userId: string; name: string; devices: number }) {
  const router = useRouter();
  const [error, setError] = useState("");

  async function remove() {
    const note = devices > 0 ? ` Their ${devices === 1 ? "device keeps" : "devices keep"} enforcing the last policy but can no longer sync.` : "";
    if (!window.confirm(`Delete ${name}, their devices, logs and policy? This cannot be undone.${note}`)) return;
    const res = await fetch(`/api/admin/users/${userId}`, { method: "DELETE" });
    if (res.ok) {
      router.replace("/");
      router.refresh();
    } else {
      setError("Could not delete the User.");
    }
  }

  return (
    <p>
      <button className="danger" onClick={remove}>Delete {name}</button>
      {error && <span className="error"> {error}</span>}
    </p>
  );
}
