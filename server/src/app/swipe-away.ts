"use client";
import { useEffect, useRef, type PointerEvent as Press } from "react";

/** How far a finger goes, sideways or down, before letting go throws the toast out; a quick flick needs less. */
const SIDEWAYS = 80;
const DOWN = 32;
const FLICK = { ms: 250, px: 24 };
/** How long the throw takes. */
const OUT_MS = 200;

/**
 * A pointer handler that lets a toast be swiped away, sideways or down. A tap still presses its buttons: nothing moves
 * until the finger has gone a few pixels. [onAway] runs once it has left.
 */
export function useSwipeAway(onAway?: () => void) {
  const away = useRef(onAway);
  useEffect(() => { away.current = onAway; });
  const timer = useRef<ReturnType<typeof setTimeout>>(undefined);
  const stop = useRef<() => void>(undefined);
  useEffect(() => () => { clearTimeout(timer.current); stop.current?.(); }, []);
  if (!onAway) return {};

  return {
    onPointerDown(down: Press<HTMLElement>) {
      if (down.button !== 0) return;
      stop.current?.();
      const el = down.currentTarget;
      const { pointerId: id, clientX: x, clientY: y, timeStamp: at } = down;
      /** Which way the drag goes, once it is one. */
      let across: boolean | undefined;

      // Heard on the window: a quick pull down leaves the toast before it has counted as a drag.
      const move = (e: PointerEvent) => {
        if (e.pointerId !== id) return;
        const dx = e.clientX - x, dy = Math.max(0, e.clientY - y);
        if (across === undefined) {
          if (Math.hypot(dx, dy) < 8) return;
          across = Math.abs(dx) > dy;
          // From here the drag is the toast's: no button under the finger is pressed by letting go.
          el.setPointerCapture(id);
        }
        el.style.transition = "none";
        el.style.translate = across ? `${dx}px 0` : `0 ${dy}px`;
        el.style.opacity = String(1 - Math.min(0.7, across ? Math.abs(dx) / el.offsetWidth : dy / 120));
      };
      const end = (e: PointerEvent) => {
        if (e.pointerId !== id) return;
        stop.current?.();
        if (across === undefined) return;
        const moved = across ? e.clientX - x : Math.max(0, e.clientY - y);
        const far = Math.abs(moved) > (across ? SIDEWAYS : DOWN) || (Math.abs(moved) > FLICK.px && e.timeStamp - at < FLICK.ms);
        el.style.transition = `translate ${OUT_MS}ms ease-out, opacity ${OUT_MS}ms ease-out`;
        if (e.type === "pointercancel" || !far) {
          el.style.translate = "";
          el.style.opacity = "";
          return;
        }
        el.dataset.swiped = "";
        el.style.translate = across ? `${Math.sign(moved) * 110}vw 0` : "0 40vh";
        el.style.opacity = "0";
        timer.current = setTimeout(() => away.current?.(), OUT_MS);
      };
      stop.current = () => {
        window.removeEventListener("pointermove", move);
        window.removeEventListener("pointerup", end);
        window.removeEventListener("pointercancel", end);
      };
      window.addEventListener("pointermove", move);
      window.addEventListener("pointerup", end);
      window.addEventListener("pointercancel", end);
    },
  };
}
