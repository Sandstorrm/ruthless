"use client";
import { useState } from "react";

/** Issues a one-time pairing token for the User. It is shown once and never stored in plain text. */
export function PairingButton({ userId }: { userId: string }) {
  const [token, setToken] = useState<{ pairingToken: string; expiresAt: number } | null>(null);
  const [error, setError] = useState("");

  async function issue() {
    setError("");
    const res = await fetch(`/api/admin/users/${userId}/pairing-tokens`, { method: "POST", headers: { "Content-Type": "application/json" }, body: "{}" });
    if (res.ok) setToken(await res.json());
    else setError("Could not make a pairing token.");
  }

  return (
    <div>
      <button className="secondary" onClick={issue}>Pair a device</button>
      {error && <span className="error"> {error}</span>}
      {token && (
        <p className="token">
          <code>{token.pairingToken}</code>
          <br />
          <small>One use. Expires {new Date(token.expiresAt).toLocaleString()}. Enter it on the tablet; it will not be shown again.</small>
        </p>
      )}
    </div>
  );
}
