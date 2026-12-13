"use client";
import { createContext, useCallback, useContext, useEffect, useRef, useState, type HTMLAttributes, type ReactNode } from "react";
import { useSwipeAway } from "./swipe-away";

type Show = (message: string) => void;
const ToastContext = createContext<Show>(() => {});
/** The part of the dock that holds things that stay (the unsaved-changes bar), under the toasts. Null until the dock has rendered. */
const StickyContext = createContext<HTMLElement | null>(null);

const SHOW_MS = 5000;
/** How long the slide out takes (globals.css, `snack-out`), before the toast is taken out of the page. */
export const SLIDE_OUT_MS = 450;
/** More than this at once and the oldest goes. */
const MAX_TOASTS = 4;

/** Snackbars for the panel: `useToast()("Saved")` shows one for a few seconds. Several at once stack, the newest at the bottom. */
export const useToast = () => useContext(ToastContext);

/** Where a snackbar that stays (the save bar) is drawn, at the bottom of the dock. */
export const useStickySlot = () => useContext(StickyContext);

/**
 * The one snackbar. It slides up from the bottom of the screen and, when [leaving], back down to it; the space it takes
 * opens and closes with it, so the items above move smoothly. Items lower in the stack paint over it, so it slides under them.
 * Toasts use it as it is; the save bar adds `sticky`, which keeps it in the bottom spot. With [onSwipe] it can be swiped
 * away, sideways or down.
 */
export function Snackbar({ sticky, leaving, onSwipe, className, ...rest }: HTMLAttributes<HTMLDivElement> & { sticky?: boolean; leaving?: boolean; onSwipe?: () => void }) {
  const swipe = useSwipeAway(onSwipe);
  return (
    <div className={leaving ? "snack leaving" : "snack"}>
      <div {...rest} {...swipe} className={["snackbar", sticky && "sticky", onSwipe && "swipes", className].filter(Boolean).join(" ")} inert={leaving || rest.inert} />
    </div>
  );
}

export function ToastProvider({ children }: { children: ReactNode }) {
  const [toasts, setToasts] = useState<{ id: number; message: string; leaving?: boolean }[]>([]);
  const [slot, setSlot] = useState<HTMLElement | null>(null);
  const next = useRef(0);
  const timers = useRef(new Set<ReturnType<typeof setTimeout>>());
  /** Slides the toast out, then takes it away. */
  const dismiss = useCallback((id: number) => {
    setToasts((all) => all.map((t) => (t.id === id ? { ...t, leaving: true } : t)));
    const timer = setTimeout(() => {
      timers.current.delete(timer);
      setToasts((all) => all.filter((t) => t.id !== id));
    }, SLIDE_OUT_MS);
    timers.current.add(timer);
  }, []);
  const show = useCallback<Show>((message) => {
    const id = next.current++;
    setToasts((all) => [...all, { id, message }]);
    const timer = setTimeout(() => {
      timers.current.delete(timer);
      dismiss(id);
    }, SHOW_MS);
    timers.current.add(timer);
  }, [dismiss]);
  // Past the limit the oldest one that is still showing goes early.
  useEffect(() => {
    const showing = toasts.filter((t) => !t.leaving);
    if (showing.length > MAX_TOASTS) dismiss(showing[0].id);
  }, [toasts, dismiss]);
  useEffect(() => {
    const pending = timers.current;
    return () => pending.forEach(clearTimeout);
  }, []);
  return (
    <ToastContext value={show}>
      <StickyContext value={slot}>
        {children}
        <div className="dock">
          <div className="toasts" role="status" aria-live="polite">
            {toasts.map((t) => <Snackbar key={t.id} leaving={t.leaving} onSwipe={() => dismiss(t.id)}>{t.message}</Snackbar>)}
          </div>
          <div className="dock-sticky" ref={setSlot} />
        </div>
      </StickyContext>
    </ToastContext>
  );
}
