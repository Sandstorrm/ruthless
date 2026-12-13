"use client";
// Keeps the page still under an open popup on a touch screen. `overflow: hidden` on the page is enough for a mouse, but once
// the on-screen keyboard is up, a finger drags the whole screen about: the page, the popup and its bar. So a drag only moves
// what can scroll under it, and while the keyboard is up the popup is fitted into the part of the screen that is left.
import { useEffect } from "react";
import { placeAgain, TYPED } from "./in-page-popup";

/** How a popup makes way for the keyboard, or comes back. */
const MOVE = { duration: 300, easing: "cubic-bezier(0.2, 0, 0, 1)" };
/** How long the screen has to hold still first: a phone reports a keyboard in steps, and moving at each one shook the popup. */
const QUIET_MS = 90;

let held = 0;
let release: (() => void) | null = null;

/** Put in whatever is modal: the page holds still while [open]. */
export function useStillPage(open: boolean) {
  useEffect(() => {
    if (!open) return;
    if (held++ === 0) release = hold();
    return () => {
      if (--held === 0) { release?.(); release = null; }
    };
  }, [open]);
}

/** The nearest thing at or above [from] that can still scroll the way the finger moves ([delta]; 0 while that is not known). */
function scroller(from: Element | null, across: boolean, delta: number): Element | null {
  for (let el = from; el && el !== document.body && el !== document.documentElement; el = el.parentElement) {
    const style = getComputedStyle(el);
    const [overflow, size, all, at] = across ? [style.overflowX, el.clientWidth, el.scrollWidth, el.scrollLeft] : [style.overflowY, el.clientHeight, el.scrollHeight, el.scrollTop];
    // A finger moving down or right asks for what is before, so there has to be some.
    if ((overflow === "auto" || overflow === "scroll") && all > size + 1 && (delta === 0 || (delta > 0 ? at > 0 : at + size < all - 1))) return el;
  }
  return null;
}

const moving = new WeakMap<Element, Animation[]>();

/**
 * Runs [write], which changes where the open popups belong, and takes each there from where it is on screen. Position and
 * height themselves are animated, never a transform: that would carry the popup's save bar (`position: fixed`) off with it.
 */
function glide(write: () => void): Promise<unknown> {
  const popups = [...document.querySelectorAll<HTMLDialogElement>("dialog:modal")];
  const spot = (popup: HTMLDialogElement) => {
    const box = popup.getBoundingClientRect();
    const bar = popup.querySelector<HTMLElement>(".dock");
    return { top: box.top, height: box.height, bar, barAt: bar?.getBoundingClientRect().bottom ?? 0 };
  };
  const before = popups.map(spot);
  for (const popup of popups) moving.get(popup)?.forEach((a) => a.cancel());
  write();
  if (window.matchMedia("(prefers-reduced-motion: reduce)").matches) return Promise.resolve();
  const all: Animation[] = [];
  popups.forEach((popup, i) => {
    const from = before[i], to = spot(popup);
    const mine: Animation[] = [];
    if (Math.abs(from.top - to.top) > 1 || Math.abs(from.height - to.height) > 1) {
      // A popup that is part of the page is placed in the page's measure, any other in the screen's.
      const shift = popup.hasAttribute("data-in-page") ? window.scrollY : 0;
      const at = (s: typeof to) => ({ top: `${s.top + shift}px`, bottom: "auto", marginTop: "0px", marginBottom: "0px", height: `${s.height}px`, maxHeight: `${s.height}px` });
      mine.push(popup.animate([at(from), at(to)], MOVE));
    }
    if (to.bar && Math.abs(from.barAt - to.barAt) > 1) mine.push(to.bar.animate([{ translate: `-50% ${from.barAt - to.barAt}px` }, { translate: "-50% 0px" }], MOVE));
    moving.set(popup, mine);
    all.push(...mine);
  });
  return Promise.all(all.map((a) => a.finished)).catch(() => {}); // Cancelled: a newer move has taken over.
}

/** Scrolls [field] back into sight inside its popup, without moving the page. */
function reveal(field: Element) {
  const box = scroller(field.parentElement, false, 0);
  if (!box) return;
  const around = box.getBoundingClientRect(), at = field.getBoundingClientRect();
  if (at.bottom > around.bottom - 16) box.scrollBy({ top: at.bottom - around.bottom + 16, behavior: "smooth" });
  else if (at.top < around.top + 16) box.scrollBy({ top: at.top - around.top - 16, behavior: "smooth" });
}

function hold(): () => void {
  let x = 0, y = 0, downX = 0, downY = 0;
  const start = (e: TouchEvent) => { x = downX = e.touches[0].clientX; y = downY = e.touches[0].clientY; };
  const move = (e: TouchEvent) => {
    if (e.touches.length !== 1 || !e.cancelable) return; // Two fingers zoom.
    const dx = e.touches[0].clientX - x, dy = e.touches[0].clientY - y;
    x = e.touches[0].clientX;
    y = e.touches[0].clientY;
    const target = e.target as Element;
    const across = Math.abs(dx) > Math.abs(dy);
    // A slider is dragged, and a field's text is scrubbed sideways.
    if (target.matches("input[type=range]") || (across && target.matches("input, textarea"))) return;
    if (!scroller(target, across, across ? dx : dy)) e.preventDefault();
  };

  const root = document.documentElement;
  const view = window.visualViewport;

  // iPhone scrolls the whole page to bring a tapped field above the keyboard. For the moment the field takes the focus it is
  // told the field is far up, so it scrolls nothing, and the popup makes way by itself instead (settle, below).
  const ios = CSS.supports("-webkit-touch-callout", "none");
  const typed = (target: EventTarget | null) => (ios && target instanceof HTMLElement && target.matches(TYPED) && target.closest("dialog:modal") ? target : null);
  const faraway = (field: HTMLElement) => {
    field.style.transform = "translateY(-2000px)";
    requestAnimationFrame(() => { field.style.transform = ""; });
  };
  const tap = (e: TouchEvent) => {
    const field = typed(e.target);
    if (!field || field === document.activeElement || !e.cancelable || Math.hypot(e.changedTouches[0].clientX - downX, e.changedTouches[0].clientY - downY) > 10) return;
    e.preventDefault(); // Or the phone focuses it itself, where it is.
    pinned = window.scrollY;
    faraway(field);
    field.focus({ preventScroll: true });
  };
  // Should it scroll all the same while a field has the focus, the page is put straight back.
  let pinned: number | null = null;
  const focused = (e: FocusEvent) => {
    const field = typed(e.target);
    if (!field) return;
    pinned = window.scrollY;
    faraway(field); // Also for the keyboard's own arrows to the next field.
  };
  const blurred = () => { pinned = null; };
  const unscroll = () => {
    if (pinned !== null && window.scrollY !== pinned && document.activeElement?.matches(TYPED)) window.scrollTo(0, pinned);
  };

  const clear = () => {
    delete root.dataset.keyboard;
    for (const name of ["--vv-top", "--vv-bottom", "--vv-height", "--vv-page-top"]) root.style.removeProperty(name);
  };
  const fit = () => {
    if (!view || root.clientHeight - view.height * view.scale <= 120) {
      const was = root.hasAttribute("data-keyboard");
      clear();
      // The keyboard may have scrolled the page: the popup goes to the middle of what is in sight now.
      if (was) placeAgain();
      return;
    }
    // Read everything, then write: asking the viewport anything in between lays the popup out with half of the new values.
    const { height, offsetTop, pageTop } = view;
    const bottom = Math.max(0, root.clientHeight - offsetTop - height);
    root.style.setProperty("--vv-top", `${offsetTop}px`);
    root.style.setProperty("--vv-height", `${height}px`);
    root.style.setProperty("--vv-page-top", `${pageTop}px`); // For a popup that is part of the page (in-page-popup.ts).
    root.style.setProperty("--vv-bottom", `${bottom}px`);
    root.dataset.keyboard = "";
  };
  // Once the screen has held still: one move to the new place, and then the field being typed into is brought into sight.
  let quiet: ReturnType<typeof setTimeout> | undefined, last = 0;
  const settle = () => {
    const height = Math.round(view?.height ?? 0);
    const resized = height !== last;
    last = height;
    void glide(fit).then(() => {
      const field = document.activeElement;
      // Not after a mere scroll, which would fight the finger.
      if (resized && field?.matches(TYPED)) reveal(field);
    });
  };
  const soon = () => {
    clearTimeout(quiet);
    quiet = setTimeout(settle, QUIET_MS);
  };

  document.addEventListener("touchstart", start, { passive: true });
  document.addEventListener("touchmove", move, { passive: false });
  document.addEventListener("touchend", tap, { passive: false });
  document.addEventListener("focusin", focused);
  document.addEventListener("focusout", blurred);
  window.addEventListener("scroll", unscroll);
  view?.addEventListener("resize", soon);
  view?.addEventListener("scroll", soon);
  window.addEventListener("scroll", soon, { passive: true });
  last = Math.round(view?.height ?? 0);
  fit();
  return () => {
    document.removeEventListener("touchstart", start);
    document.removeEventListener("touchmove", move);
    document.removeEventListener("touchend", tap);
    document.removeEventListener("focusin", focused);
    document.removeEventListener("focusout", blurred);
    window.removeEventListener("scroll", unscroll);
    view?.removeEventListener("resize", soon);
    view?.removeEventListener("scroll", soon);
    window.removeEventListener("scroll", soon);
    clearTimeout(quiet);
    clear();
  };
}
