"use client";
import { useRouter } from "next/navigation";
import { useState, type FormEvent } from "react";

export function AuthForm({ mode }: { mode: "setup" | "login" }) {
  const router = useRouter();
  const [error, setError] = useState("");
  const [busy, setBusy] = useState(false);

  async function submit(e: FormEvent<HTMLFormElement>) {
    e.preventDefault();
    const f = new FormData(e.currentTarget);
    const password = String(f.get("password"));
    if (mode === "setup" && password !== f.get("confirm")) return setError("The passwords do not match.");
    setBusy(true);
    setError("");
    const body = mode === "setup" ? { setupCode: String(f.get("code")), password } : { password };
    const res = await fetch(`/api/admin/${mode}`, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body) });
    if (res.ok) {
      router.replace(mode === "setup" ? "/login" : "/");
      router.refresh();
      return;
    }
    const data = await res.json().catch(() => ({}));
    setBusy(false);
    setError(
      data.error === "locked" ? `Too many attempts. Try again in ${Math.ceil(data.retryAfterMs / 60000)} minute(s).`
      : data.error === "invalid" ? (mode === "setup" ? "That setup code is wrong." : "Wrong password.")
      : "Something went wrong.",
    );
  }

  return (
    <form onSubmit={submit}>
      {mode === "setup" && <input name="code" placeholder="Setup code from the server log" autoComplete="off" required />}
      <input name="password" type="password" placeholder={mode === "setup" ? "New password (8+ characters)" : "Password"} minLength={mode === "setup" ? 8 : undefined} autoComplete={mode === "setup" ? "new-password" : "current-password"} required />
      {mode === "setup" && <input name="confirm" type="password" placeholder="New password again" autoComplete="new-password" required />}
      <button disabled={busy}>{mode === "setup" ? "Set password" : "Log in"}</button>
      {error && <p className="error">{error}</p>}
    </form>
  );
}
