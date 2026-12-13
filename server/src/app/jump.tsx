"use client";
// Going to where something is set, and back. A `JumpLink` takes you to the spot, which is flashed (see FlashTarget), and
// a toast with a Return button brings you back: same page, same scroll, and the popup you came from open again.
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { createContext, useContext, useEffect, useRef, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { flashAgain } from "./flash-target";
import { Icon } from "./icons";
import { Snackbar, useStickySlot } from "./toast";

/** A popup to open again on the way back: [key] names who owns it, [data] is where you were inside it. */
export interface Reopen {
  key: string;
  /** What the toast calls the place. */
  label: string;
  data?: Record<string, string>;
}

interface Point { path: string; y: number; label: string; reopen?: Reopen }

/** Put around a popup's content: a jump made from inside it comes back to it. */
export const ReturnHere = createContext<Reopen | null>(null);

/** A link to where something is set. A plain `#id` on the same page, so the browser says the address changed. */
export function JumpLink({ href, onClick, className, title, children }: { href: string; onClick?: () => void; className?: string; title?: string; children: ReactNode }) {
  const here = useContext(ReturnHere);
  const pathname = usePathname();
  const [path, hash] = href.split("#");
  const props = { className, title, onClick, "data-jump": "", "data-reopen": here ? JSON.stringify(here) : undefined };
  return path === "" || path === pathname
    ? <a href={`#${hash ?? ""}`} {...props}>{children}</a>
    : <Link href={href} {...props}>{children}</Link>;
}

let wanted: Reopen | null = null;
const listeners = new Set<() => void>();

function reopen(r: Reopen | undefined) {
  wanted = r ?? null;
  listeners.forEach((f) => f());
}

/** For whoever owns a popup: [open] runs when Return asks for it, with where you were inside. */
export function useReopen(key: string, open: (data: Record<string, string>) => void) {
  const latest = useRef(open);
  useEffect(() => { latest.current = open; });
  useEffect(() => {
    const check = () => {
      if (wanted?.key !== key) return;
      const { data } = wanted;
      wanted = null;
      latest.current(data ?? {});
    };
    check();
    listeners.add(check);
    return () => { listeners.delete(check); };
  }, [key]);
}

/** The toast after a jump. Put it once in the panel's layout, inside the ToastProvider. */
export function JumpReturn() {
  const pathname = usePathname();
  const router = useRouter();
  const slot = useStickySlot();
  /** Where Return leads, and the page it is offered on. */
  const [offer, setOffer] = useState<{ back: Point; at: string } | null>(null);
  const jumping = useRef<{ back: Point; to: string } | null>(null);
  const returning = useRef<Point | null>(null);

  // Heard before the page's own handlers (and before a leave-without-saving guard stops the click).
  useEffect(() => {
    const click = (e: MouseEvent) => {
      if (e.button !== 0 || e.metaKey || e.ctrlKey || e.shiftKey || e.altKey) return;
      const link = (e.target as Element | null)?.closest?.("a[href]") as HTMLAnchorElement | null;
      if (!link) return;
      // Another link, say after a jump was stopped by a leave-without-saving guard: that jump is off.
      if (!link.hasAttribute("data-jump")) { jumping.current = null; return; }
      const to = new URL(link.href, location.href);
      const from = link.dataset.reopen ? (JSON.parse(link.dataset.reopen) as Reopen) : undefined;
      const back = { path: location.pathname + location.search, y: window.scrollY, label: from?.label ?? document.title.split(" · ")[0], reopen: from };
      if (to.pathname !== location.pathname) {
        jumping.current = { back, to: to.pathname };
        return;
      }
      setOffer({ back, at: to.pathname });
      if (to.hash === location.hash) flashAgain(); // The address does not change, so nothing else says so.
    };
    document.addEventListener("click", click, true);
    return () => document.removeEventListener("click", click, true);
  }, []);

  useEffect(() => {
    const back = returning.current;
    if (back && back.path.split("?")[0] === pathname) {
      returning.current = null;
      // Once the page has laid out: scrolled to where it was, and the popup open again. A timer, not an animation frame,
      // which a page that is not painting never gets.
      setTimeout(() => { window.scrollTo(0, back.y); reopen(back.reopen); }, 60);
      return;
    }
    const jump = jumping.current;
    if (jump?.to === pathname) {
      jumping.current = null;
      setOffer({ back: jump.back, at: pathname });
      return;
    }
    // Gone somewhere else by hand: the way back is no longer wanted.
    setOffer((o) => (o && o.at !== pathname ? null : o));
  }, [pathname]);

  function goBack() {
    if (!offer) return;
    const { back } = offer;
    setOffer(null);
    if (back.path === location.pathname + location.search) {
      history.replaceState(history.state, "", back.path);
      window.scrollTo({ top: back.y, behavior: "smooth" });
      reopen(back.reopen);
      return;
    }
    returning.current = back;
    router.push(back.path, { scroll: false });
  }

  if (!offer || !slot) return null;
  return createPortal(
    <Snackbar sticky className="jump" role="region" aria-label="Go back" onSwipe={() => setOffer(null)}>
      <span className="grow">From {offer.back.label}</span>
      <button type="button" onClick={goBack}><Icon name="back" />Return</button>
      <button type="button" className="icon-btn jump-close" aria-label="Dismiss" onClick={() => setOffer(null)}><Icon name="close" /></button>
    </Snackbar>,
    slot,
  );
}
