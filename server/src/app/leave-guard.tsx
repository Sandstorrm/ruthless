"use client";
import { useRouter } from "next/navigation";
import { useEffect, useState, type ReactNode } from "react";
import { ConfirmDialog } from "./confirm-dialog";

/**
 * Asks before the page is left with edits that are not saved. Render what it returns anywhere in the page, and pass
 * `active` while there are unsaved edits.
 *
 * Closing or reloading the tab gets the browser's own prompt (`beforeunload`). A click on a link inside the panel (the
 * rail, a crumb, a User card) is a client-side navigation, which `beforeunload` never sees, so a capturing click listener
 * stops it and opens a "Leave without saving?" dialog instead; Leave then goes where the link pointed. The browser's
 * Back button is not covered: the App Router gives a page no way to stop it.
 */
export function useLeaveGuard(active: boolean): ReactNode {
  const router = useRouter();
  const [target, setTarget] = useState<string | null>(null);

  useEffect(() => {
    if (!active) return;
    const warn = (e: BeforeUnloadEvent) => e.preventDefault();
    const click = (e: MouseEvent) => {
      if (e.defaultPrevented || e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
      const link = (e.target as Element | null)?.closest?.("a[href]") as HTMLAnchorElement | null;
      if (!link || (link.target && link.target !== "_self") || link.hasAttribute("download")) return;
      const url = new URL(link.href, location.href);
      // Another site, or this very page (a #fragment): nothing is lost.
      if (url.origin !== location.origin || (url.pathname === location.pathname && url.search === location.search)) return;
      e.preventDefault();
      e.stopPropagation();
      setTarget(url.pathname + url.search + url.hash);
    };
    window.addEventListener("beforeunload", warn);
    document.addEventListener("click", click, true);
    return () => {
      window.removeEventListener("beforeunload", warn);
      document.removeEventListener("click", click, true);
    };
  }, [active]);

  return (
    <ConfirmDialog
      open={target !== null}
      title="Leave without saving?"
      confirmLabel="Leave"
      onConfirm={() => {
        const to = target;
        setTarget(null);
        if (to) router.push(to);
      }}
      onCancel={() => setTarget(null)}
    >
      <p>You have changes that are not saved. If you leave now they are lost.</p>
    </ConfirmDialog>
  );
}
