"use client";
import { useRouter } from "next/navigation";
import { useEffect, useState, type FormEvent } from "react";
import { Icon } from "@/app/icons";
import { useToast } from "@/app/toast";
import type { AddressCheck } from "@/lib/server-check";
import { isLoopback, MAX_SERVER_URLS, parseServerUrl } from "@/lib/server-url";

/** What the check says, in words. */
function checkText(c: AddressCheck): { text: string; ok: boolean } {
  switch (c.result) {
    case "ok": return { text: `Reached in ${c.ms} ms. It is this Server.`, ok: true };
    case "other_server": return { text: "It answers, but it is not this Server.", ok: false };
    case "bad_answer": return { text: `It answered with an error (${c.status}). Is this the Server's address?`, ok: false };
    case "unreachable": return { text: `Could not reach it: ${c.reason}.`, ok: false };
  }
}

/**
 * The addresses Guards reach the Server at, in the order they try them: the first one is the Server URL (the Dock and the pairing QR codes use it), the
 * others are tried when it does not answer. Each has to be an address a tablet can open, so not localhost. Until an address is saved, the first field
 * offers the address this page is open on.
 */
export function ServerUrlSettings({ saved }: { saved: string[] }) {
  const router = useRouter();
  const toast = useToast();
  const [rows, setRows] = useState<string[]>(saved.length > 0 ? saved : [""]);
  const [message, setMessage] = useState("");
  const [busy, setBusy] = useState(false);
  /** What the check said about the address in each row, by row. Cleared when the row is edited. */
  const [checks, setChecks] = useState<Record<number, AddressCheck | "checking" | undefined>>({});

  useEffect(() => {
    if (saved.length === 0) setRows([window.location.origin]);
  }, [saved.length]);

  const cleaned = rows.map((r) => (r.trim() === "" ? "" : parseServerUrl(r)));
  const filled = cleaned.filter((c) => c !== "");
  const invalid = cleaned.some((c) => c === null);
  const urls = filled.filter((c): c is string => c !== null);
  const changed = JSON.stringify(urls) !== JSON.stringify(saved);

  const set = (i: number, value: string) => { setRows(rows.map((r, j) => (j === i ? value : r))); setMessage(""); setChecks((c) => ({ ...c, [i]: undefined })); };
  const move = (i: number, by: -1 | 1) => {
    const next = [...rows];
    [next[i], next[i + by]] = [next[i + by]!, next[i]!];
    setRows(next);
    setChecks({});
  };
  const remove = (i: number) => { setRows(rows.length > 1 ? rows.filter((_, j) => j !== i) : [""]); setChecks({}); };

  async function check(i: number, url: string) {
    setChecks((c) => ({ ...c, [i]: "checking" }));
    const failed: AddressCheck = { result: "unreachable", reason: "the check itself failed" };
    try {
      const res = await fetch("/api/admin/settings/server-url/check", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ serverUrl: url }) });
      const result = res.ok ? ((await res.json()) as AddressCheck) : failed;
      setChecks((c) => ({ ...c, [i]: result }));
    } catch {
      setChecks((c) => ({ ...c, [i]: failed }));
    }
  }

  async function save(list: string[], done: string) {
    setBusy(true);
    const res = await fetch("/api/admin/settings/server-url", { method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ serverUrls: list }) });
    setBusy(false);
    if (!res.ok) return setMessage("Could not save.");
    setMessage("");
    toast(done);
    router.refresh();
  }

  function submit(e: FormEvent) {
    e.preventDefault();
    if (invalid) return setMessage("Enter full addresses, like http://192.168.1.10:5377 or https://ruthless.example.com.");
    if (urls.length === 0) return setMessage("Enter at least one address, or use Clear.");
    void save(urls, urls.length === 1 ? "Server URL saved." : "Server addresses saved.");
  }

  return (
    <form className="card" onSubmit={submit}>
      <div className="setting">
        <div>
          <strong>Server addresses</strong>
          <small>How devices reach this Server. They try these in order and use the first that answers, so put the one on your home network first and the one for everywhere else after it. Pairing QR codes carry them.</small>
        </div>
      </div>
      <div className="addresses">
        {rows.map((row, i) => {
          const url = cleaned[i];
          return (
            <div key={i} className="address-row">
              <label className="field">
                <input value={row} onChange={(e) => set(i, e.target.value)} placeholder=" " inputMode="url" autoComplete="off" spellCheck={false} />
                <span>{rows.length === 1 ? "Server URL" : `Server URL ${i + 1}`}</span>
              </label>
              <button type="button" className="secondary check-btn" disabled={!url || checks[i] === "checking"} onClick={() => url && void check(i, url)} title="Ask this address for the Server's answer, from the Server">{checks[i] === "checking" && <span className="loader" />}Check</button>
              <button type="button" className="icon-btn" aria-label={`Move Server URL ${i + 1} up`} title="Try it earlier" disabled={i === 0} onClick={() => move(i, -1)}><span className="flip"><Icon name="down" /></span></button>
              <button type="button" className="icon-btn" aria-label={`Move Server URL ${i + 1} down`} title="Try it later" disabled={i === rows.length - 1} onClick={() => move(i, 1)}><Icon name="down" /></button>
              <button type="button" className="icon-btn" aria-label={`Remove Server URL ${i + 1}`} title="Remove this address" disabled={rows.length === 1 && row === ""} onClick={() => remove(i)}><Icon name="trash" /></button>
              {typeof checks[i] === "object" && (() => { const t = checkText(checks[i] as AddressCheck); return <small className={t.ok ? "ok-text" : "error"} role="status">{t.text}</small>; })()}
              {url === null && <small className="error">Not a usable address. Use a full one, with http:// or https://.</small>}
              {url && isLoopback(url) && <small className="error">That address only works on this machine. Devices can't reach it.</small>}
              {url && url.startsWith("http://") && !isLoopback(url) && <small className="muted">Plain http: fine on your own network. Use https for an address devices reach over the internet.</small>}
            </div>
          );
        })}
      </div>
      {saved.length === 0 && <small className="muted">Not saved yet. The first address is the one of the page you are on; save it to turn on pairing QR codes.</small>}
      {message && <small className="error" role="alert">{message}</small>}
      <div className="card-actions">
        {saved.length > 0 && <button type="button" className="danger" onClick={() => void save([], "Server addresses cleared.")} disabled={busy}>Clear</button>}
        <button type="button" className="secondary" onClick={() => setRows([...rows, ""])} disabled={busy || rows.length >= MAX_SERVER_URLS}><Icon name="plus" />Add address</button>
        {rows.length >= MAX_SERVER_URLS && <small className="why">{MAX_SERVER_URLS} addresses is the most.</small>}
        <span className="grow" />
        <button disabled={busy || !changed}>{busy && <span className="loader" />}Save</button>
      </div>
    </form>
  );
}
