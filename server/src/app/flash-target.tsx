"use client";
import { usePathname } from "next/navigation";
import { useEffect } from "react";

/** How long the panel's cards take to fade in on arrival (`.panel > *`: 600 ms plus up to 180 ms of delay). */
const ARRIVAL_MS = 800;
/** How long the highlight stays. */
const FLASH_MS = 1800;
const AGAIN = "flash-again";

/**
 * Tints [el] for a moment and lets it fade back to its own look. Run from here, not by a class that sets `animation`: that
 * takes the place of the element's own entrance animation, which then plays again (a second fade in) when the class goes.
 */
function highlight(el: HTMLElement): Animation {
  const tint = "color-mix(in srgb, var(--md-primary) 24%, transparent)";
  // A bare row has no corners of its own to tint; a card keeps the ones it has.
  const shape = getComputedStyle(el).borderTopLeftRadius === "0px" ? { borderRadius: "var(--shape-md)" } : {};
  // The shadow pads the tint without moving anything.
  const lit = { ...shape, backgroundColor: tint, boxShadow: `0 0 0 0.5rem ${tint}` };
  return el.animate([lit, { ...lit, offset: 0.55 }, { ...shape }], { duration: FLASH_MS, easing: "ease-out" });
}

/** Flashes the spot the address points at once more, for a link to where you already are. */
export const flashAgain = () => window.dispatchEvent(new Event(AGAIN));

/**
 * Like searching in Samsung's Settings: a link to `/page#some-id` scrolls that element into view and flashes it for a moment.
 * Put it once in the layout. It looks at the address on arrival at a page and whenever the hash changes.
 */
export function FlashTarget() {
  const pathname = usePathname();
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    let running: Animation | undefined;
    let first = true;
    const flash = () => {
      const id = decodeURIComponent(window.location.hash.slice(1));
      const el = id ? document.getElementById(id) : null;
      if (!el) return;
      clearTimeout(timer);
      running?.cancel();
      el.scrollIntoView({ block: "center" });
      // On arrival the page's cards are still fading in (up to 780 ms), so the flash waits for them.
      timer = setTimeout(() => { running = highlight(el); }, first ? ARRIVAL_MS : 0);
    };
    flash();
    first = false;
    window.addEventListener("hashchange", flash);
    window.addEventListener(AGAIN, flash);
    return () => { window.removeEventListener("hashchange", flash); window.removeEventListener(AGAIN, flash); clearTimeout(timer); running?.cancel(); };
  }, [pathname]);
  return null;
}
