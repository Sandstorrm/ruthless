"use client";
import { useCallback, useEffect, useRef, useState } from "react";
import { Icon } from "@/app/icons";
import { Modal } from "@/app/confirm-dialog";
import { TypeSignInButton } from "./type-sign-in-button";

type Current = { app: string | null; label?: string; screenOn?: boolean };

/** What the Server says when a live action cannot run (`error` of its answer). */
const WHY: Record<string, string> = {
  offline: "The tablet is offline.",
  timeout: "The tablet did not answer in time.",
  refused: "This Guard is too old for that. Update it first.",
  failed: "The tablet could not do it.",
};

const POLL_APP_MS = 4_000;
const WATCH_PAUSE_MS = 1_500;

/**
 * The live tools for one tablet (spec: Live tools): the app in front, kept fresh while the dialog is open; a screenshot
 * on demand, or Watch for one after another; and the find-it sound. Nothing is stored: a screenshot lives in this page.
 */
export function LiveViewButton({ deviceId, name, canScreenshot, docked, signIn }: { deviceId: string; name: string; canScreenshot: boolean; docked: boolean; signIn: { email: boolean; password: boolean } }) {
  const [open, setOpen] = useState(false);
  /** undefined while the first answer is awaited, null when the tablet could not say. */
  const [current, setCurrent] = useState<Current | null | undefined>(undefined);
  const [shot, setShot] = useState<string | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [busy, setBusy] = useState(false);
  const [watching, setWatching] = useState(false);
  const [finding, setFinding] = useState(false);
  /** What the last Type email or Type password said. */
  const [typed, setTyped] = useState<{ message: string; ok: boolean } | null>(null);
  const openRef = useRef(false);
  const watchRef = useRef(false);
  const shotRef = useRef<string | null>(null);

  const why = async (res: Response | null, fallback: string) => {
    const body = (await res?.json().catch(() => ({}))) as { error?: string; message?: string; detail?: string };
    return body.detail && body.error === "failed" ? body.detail : body.message ?? (body.error && WHY[body.error]) ?? fallback;
  };

  const readApp = useCallback(async () => {
    const res = await fetch(`/api/admin/devices/${deviceId}/current-app`, { method: "POST" }).catch(() => null);
    if (!openRef.current) return;
    // The error line belongs to the buttons; this poll must not clear it.
    if (res?.ok) setCurrent((await res.json()) as Current); else setCurrent(null);
  }, [deviceId]);

  const takeShot = useCallback(async (): Promise<boolean> => {
    const res = await fetch(`/api/admin/devices/${deviceId}/screenshot`, { method: "POST" }).catch(() => null);
    if (!openRef.current) return false;
    if (!res?.ok) { setError(await why(res, "Could not get a screenshot.")); return false; }
    const url = URL.createObjectURL(await res.blob());
    if (shotRef.current) URL.revokeObjectURL(shotRef.current);
    shotRef.current = url;
    setShot(url);
    setError(null);
    return true;
  }, [deviceId]);

  // The app in front, while the dialog is open.
  useEffect(() => {
    if (!open) return;
    openRef.current = true;
    void readApp();
    const t = setInterval(readApp, POLL_APP_MS);
    return () => { openRef.current = false; clearInterval(t); };
  }, [open, readApp]);

  // Watch: one screenshot after another until stopped, the dialog closes, or one fails.
  useEffect(() => {
    watchRef.current = watching;
    if (!watching) return;
    let alive = true;
    (async () => {
      while (alive && watchRef.current && openRef.current) {
        if (!(await takeShot())) break;
        await new Promise((r) => setTimeout(r, WATCH_PAUSE_MS));
      }
      if (alive) setWatching(false);
    })();
    return () => { alive = false; };
  }, [watching, takeShot]);

  async function once() {
    setBusy(true);
    await takeShot();
    setBusy(false);
  }

  async function findIt(stop: boolean) {
    const res = await fetch(`/api/admin/devices/${deviceId}/find-it${stop ? "?stop=1" : ""}`, { method: "POST" }).catch(() => null);
    if (!res?.ok) return setError(await why(res, "Could not play the sound."));
    setError(null);
    setFinding(!stop);
  }

  function close() {
    setOpen(false);
    setWatching(false);
    if (finding) { void findIt(true); }
    if (shotRef.current) { URL.revokeObjectURL(shotRef.current); shotRef.current = null; }
    setShot(null);
    setCurrent(undefined);
    setError(null);
    setTyped(null);
  }

  const where = current === undefined ? undefined : current === null ? "Not known" : !current.screenOn && current.screenOn !== undefined ? "Screen off" : current.app === null ? "Home screen" : current.label ?? current.app;

  return (
    <>
      <button className="secondary" onClick={() => setOpen(true)} title="See the app in front, take a screenshot, or make it ring"><Icon name="eye" />Live</button>
      <Modal open={open} title={name} onClose={close} wide>
        <p className="live-app">
          <span className="meta">In front</span>
          {where === undefined ? <span className="loader" /> : <strong>{where}</strong>}
          {current?.app && current.label && <span className="meta">{current.app}</span>}
        </p>
        <div className="live-shot" aria-live="polite">
          {/* eslint-disable-next-line @next/next/no-img-element */}
          {shot ? <img src={shot} alt={`Screenshot of ${name}`} /> : <span>{canScreenshot ? "No screenshot yet." : "Screenshots are not set up on this tablet yet."}</span>}
        </div>
        {error && <p className="live-error" role="alert">{error}</p>}
        <div className="live-actions">
          <button className="secondary" disabled={busy || watching || !canScreenshot} onClick={once}>{busy ? <span className="loader" /> : <Icon name="camera" />}Screenshot</button>
          <button className={watching ? "secondary on" : "secondary"} disabled={!canScreenshot} onClick={() => setWatching((w) => !w)}>{watching ? "Stop watching" : "Watch"}</button>
          <button className={finding ? "secondary on" : "secondary"} onClick={() => findIt(finding)}><Icon name="bell" />{finding ? "Stop sound" : "Find it"}</button>
        </div>
        {(signIn.email || signIn.password) && (
          <div className="live-signin">
            <strong>Quick sign in</strong>
            {docked ? (
              <>
                <small>Tap into the field on the tablet, then press the button. Use Screenshot to see it first.</small>
                <div className="live-actions">
                  {signIn.email && <TypeSignInButton deviceId={deviceId} name={name} kind="email" onResult={(message, ok) => setTyped({ message, ok })} />}
                  {signIn.password && <TypeSignInButton deviceId={deviceId} name={name} kind="password" onResult={(message, ok) => setTyped({ message, ok })} />}
                </div>
                {typed && <small className={typed.ok ? "live-ok" : "live-error"} role={typed.ok ? "status" : "alert"}>{typed.message}</small>}
              </>
            ) : (
              <small>Typing needs the tablet in a Dock that is online.</small>
            )}
          </div>
        )}
        <div className="card-actions"><button type="button" className="link" onClick={close}>Close</button></div>
      </Modal>
    </>
  );
}
