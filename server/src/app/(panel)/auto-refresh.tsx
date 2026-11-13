"use client";
import { useRouter } from "next/navigation";
import { useEffect, useRef } from "react";

/** Waits this long after a pushed change for more to arrive, so a burst (a tablet docking changes several things) is one refresh. */
const SETTLE_MS = 150;
/** While the live connection is up, the timer only refreshes when this long has passed with nothing: the push is the real trigger. */
const BACKUP_MS = 30_000;

/**
 * Keeps the page's server data fresh while it is visible. The Server tells open panels when something changed (a tablet
 * docked or undocked, a battery reading, a device or Dock came online or went away) and the page reads its data again at
 * once. If that connection is not up, it falls back to reading every `everyMs`.
 *
 * It keeps no state and its effects do not depend on the router: a refresh gives the router a new identity, and an effect
 * that depended on it would open a new connection after every refresh.
 */
export function AutoRefresh({ everyMs = 5000 }: { everyMs?: number }) {
  const router = useRouter();
  const routerRef = useRef(router);
  routerRef.current = router;
  const connected = useRef(false);
  const lastRefresh = useRef(Date.now());

  useEffect(() => {
    const refresh = () => {
      lastRefresh.current = Date.now();
      routerRef.current.refresh();
    };
    let settle: ReturnType<typeof setTimeout> | undefined;
    const source = typeof EventSource === "undefined" ? null : new EventSource("/api/admin/events");
    if (source) {
      source.onopen = () => { connected.current = true; };
      source.onerror = () => { connected.current = false; }; // The browser reconnects by itself; the timer covers the gap.
      source.addEventListener("changed", () => {
        if (document.hidden) return;
        clearTimeout(settle);
        settle = setTimeout(refresh, SETTLE_MS);
      });
    }
    // A tab coming back to the front missed whatever was pushed while it was hidden.
    const visible = () => { if (!document.hidden) refresh(); };
    document.addEventListener("visibilitychange", visible);
    const timer = setInterval(() => {
      if (document.hidden) return;
      if (connected.current && Date.now() - lastRefresh.current < BACKUP_MS) return;
      refresh();
    }, everyMs);
    return () => {
      clearTimeout(settle);
      clearInterval(timer);
      source?.close();
      connected.current = false;
      document.removeEventListener("visibilitychange", visible);
    };
  }, [everyMs]);

  return null;
}
