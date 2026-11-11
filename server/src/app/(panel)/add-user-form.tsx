"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";

export function AddUserForm() {
  const router = useRouter();
  const [error, setError] = useState("");

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const name = String(new FormData(form).get("name")).trim();
    const res = await fetch("/api/admin/users", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ name }) });
    if (res.ok) {
      form.reset();
      setError("");
      router.refresh();
    } else {
      setError(res.status === 409 ? "A User with that name already exists." : "Could not add the User.");
    }
  }

  return (
    <form className="inline" onSubmit={submit}>
      <input name="name" placeholder="New User's name" maxLength={100} required />
      <button>Add User</button>
      {error && <span className="error">{error}</span>}
    </form>
  );
}
