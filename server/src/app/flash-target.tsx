"use client";
import { useEffect } from "react";

/** How long the panel's cards take to fade in on arrival (`.panel > *`: 600 ms plus up to 180 ms of delay). */
const ARRIVAL_MS = 800;

/**
 * Like searching in Samsung's Settings: a link to `/page#some-id` scrolls that element into view and flashes it for a moment.
 * Put it once on a page whose rows have ids. It looks at the address on arrival and whenever the hash changes.
 */
export function FlashTarget() {
  useEffect(() => {
    let timer: ReturnType<typeof setTimeout> | undefined;
    let first = true;
    const flash = () => {
      const id = decodeURIComponent(window.location.hash.slice(1));
      const el = id ? document.getElementById(id) : null;
      if (!el) return;
      clearTimeout(timer);
      el.scrollIntoView({ block: "center" });
      el.classList.remove("flash");
      // On arrival the page's cards are still fading in (up to 780 ms), so the flash waits for them.
      timer = setTimeout(() => {
        el.classList.add("flash");
        timer = setTimeout(() => el.classList.remove("flash"), 1400);
      }, first ? ARRIVAL_MS : 0);
      first = false;
    };
    flash();
    window.addEventListener("hashchange", flash);
    return () => { window.removeEventListener("hashchange", flash); clearTimeout(timer); };
  }, []);
  return null;
}
