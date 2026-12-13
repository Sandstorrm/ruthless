"use client";
import { useCallback } from "react";

/**
 * A ref for a box that scrolls: marks it with `data-above`, `data-below`, `data-left` and `data-right` while there is more to
 * scroll to that way. The stylesheet fades those edges (`.scrolls`, `.scrolls-across`), so what runs on past the box
 * dissolves instead of being sliced through.
 */
export function useScrollEdges<T extends HTMLElement>() {
  return useCallback((el: T | null) => {
    if (!el) return;
    const mark = () => {
      el.toggleAttribute("data-above", el.scrollTop > 1);
      el.toggleAttribute("data-below", el.scrollTop + el.clientHeight < el.scrollHeight - 1);
      el.toggleAttribute("data-left", el.scrollLeft > 1);
      el.toggleAttribute("data-right", el.scrollLeft + el.clientWidth < el.scrollWidth - 1);
    };
    const sizes = new ResizeObserver(mark);
    const watch = () => {
      sizes.disconnect();
      sizes.observe(el);
      for (const child of el.children) sizes.observe(child);
      mark();
    };
    const changes = new MutationObserver(watch);
    changes.observe(el, { childList: true, subtree: true });
    el.addEventListener("scroll", mark, { passive: true });
    watch();
    return () => {
      sizes.disconnect();
      changes.disconnect();
      el.removeEventListener("scroll", mark);
    };
  }, []);
}
