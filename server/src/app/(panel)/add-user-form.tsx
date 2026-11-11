"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";

export function AddUserForm() {
  const router = useRouter();
  const toast = useToast();
  const [error, setError] = useState("");

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const form = e.currentTarget;
    const name = String(new FormData(form).get("name")).trim();
    const res = await fetch("/api/admin/users", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ name }) });
    if (res.ok) {
      form.reset();
      setError("");
      toast(`Added ${name}.`);
      router.refresh();
    } else {
      setError(res.status === 409 ? "A User with that name already exists." : "Could not add the User.");
    }
  }

  return (
    <div className="add-user">
      <h3>Add a User</h3>
      <form className="inline" onSubmit={submit}>
        <label className="field"><input name="name" placeholder=" " maxLength={100} required /><span>Name</span></label>
        <button><Icon name="plus" />Add User</button>
        {error && <span className="error" role="alert">{error}</span>}
      </form>
    </div>
  );
}
