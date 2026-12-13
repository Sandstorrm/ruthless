"use client";
import { useCallback, useLayoutEffect, useRef } from "react";

const TIMING = { duration: 350, easing: "cubic-bezier(0.2, 0, 0, 1)" };

/**
 * A ref for what a row of tabs shows (`.view`). When [view] changes, the new content slides in from the side its tab is on
 * in [views], and the box grows or shrinks to fit it instead of jumping.
 */
export function useViewSlide<T extends HTMLElement>(view: string, views: readonly string[]) {
  const box = useRef<T | null>(null);
  /** What was showing at the last render, and how tall the box was. */
  const last = useRef<{ view: string; height: number } | null>(null);
  const growing = useRef<Animation | null>(null);
  // Content that loads or folds out changes the height without a render here.
  const ref = useCallback((el: T | null) => {
    box.current = el;
    if (!el) return;
    const sizes = new ResizeObserver(() => { if (last.current) last.current.height = el.offsetHeight; });
    sizes.observe(el);
    return () => {
      sizes.disconnect();
      box.current = null;
      last.current = null;
    };
  }, []);
  useLayoutEffect(() => {
    const el = box.current;
    if (!el) return;
    const was = last.current;
    const changed = was !== null && was.view !== view;
    if (changed) growing.current?.cancel();
    const height = el.offsetHeight;
    last.current = { view, height };
    if (!changed || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    const from = views.indexOf(view) > views.indexOf(was.view) ? "2.5rem" : "-2.5rem";
    el.style.overflow = "clip";
    const grow = el.animate([{ height: `${was.height}px` }, { height: `${height}px` }], TIMING);
    growing.current = grow;
    grow.onfinish = grow.oncancel = () => { el.style.overflow = ""; };
    for (const child of el.children) child.animate([{ opacity: 0, transform: `translateX(${from})` }, { opacity: 1, transform: "none" }], TIMING);
  });
  return ref;
}
