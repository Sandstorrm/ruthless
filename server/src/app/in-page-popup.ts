"use client";
// iPhone Safari paints the status bar solid as soon as anything `position: fixed` stands over the page, a popup and its dim
// included, and the soft fade there is gone until it closes. So on iOS a popup and its dim are part of the page instead, at
// the spot it is scrolled to (`dialog[data-in-page]` in the stylesheet). It stays a modal <dialog> in every other way.

/** The fields that bring up a keyboard. */
export const TYPED = "input:not([type]), input[type=text], input[type=search], input[type=email], input[type=url], input[type=tel], input[type=password], input[type=number], textarea";

/** Puts popups that are part of the page back in the middle of what the page is showing. */
export function placeAgain() {
  const root = document.documentElement;
  root.style.setProperty("--page-y", `${window.scrollY}px`);
  root.style.setProperty("--page-height", `${Math.max(root.scrollHeight, window.scrollY + window.innerHeight)}px`);
}

/** Puts [dialog] in the page, on iOS; returns the undoing. Call before `showModal()`, so it opens in its place. */
export function placeInPage(dialog: HTMLDialogElement): () => void {
  if (!CSS.supports("-webkit-touch-callout", "none")) return () => {}; // Only iOS knows this property.
  const root = document.documentElement;
  // Followed, not just read once: a page still gliding to where Return sends it takes the popup along. Not while the keyboard
  // has the screen: still-page.ts moves the popup then, once.
  const follow = () => {
    if (root.hasAttribute("data-keyboard") || document.activeElement?.matches(TYPED)) return;
    placeAgain();
  };
  placeAgain();
  dialog.dataset.inPage = "";
  window.addEventListener("scroll", follow, { passive: true });
  window.addEventListener("resize", follow);
  return () => {
    window.removeEventListener("scroll", follow);
    window.removeEventListener("resize", follow);
    delete dialog.dataset.inPage;
  };
}
