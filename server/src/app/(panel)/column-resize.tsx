"use client";
import { useEffect, useRef, useState, type KeyboardEvent, type PointerEvent, type RefObject } from "react";

/** Where a table keeps its widths, how narrow each column may get (px), and which columns must stay as wide as their contents (the element found by `selector`, plus 32 px). */
export interface ColumnOptions {
  storageKey: string;
  mins: number[];
  fit?: { column: number; selector: string }[];
}

function readSaved(key: string, count: number): number[] | null {
  try {
    const v = JSON.parse(localStorage.getItem(key) ?? "null");
    return Array.isArray(v) && v.length === count && v.every((n) => typeof n === "number" && n > 0.02) ? v : null;
  } catch {
    return null;
  }
}

function save(key: string, cols: number[] | null) {
  try {
    if (cols) localStorage.setItem(key, JSON.stringify(cols));
    else localStorage.removeItem(key);
  } catch {
    /* Storage can be blocked; the widths then last until the page is left. */
  }
}

/**
 * Column widths the user can drag, kept as shares of the table so they follow the window.
 * `null` means the table lays itself out. Only the wide layout uses them: narrow screens turn rows into cards.
 */
export function useResizableColumns(table: RefObject<HTMLTableElement | null>, { storageKey, mins: minPx, fit }: ColumnOptions) {
  const count = minPx.length;
  const [cols, setCols] = useState<number[] | null>(null);
  const live = useRef<number[] | null>(null);
  /** Where the drag in progress began. A ref, because every render makes new handlers. */
  const drag = useRef<{ x: number; widths: number[] }>({ x: 0, widths: [] });

  useEffect(() => {
    const saved = readSaved(storageKey, count);
    live.current = saved;
    setCols(saved);
  }, [storageKey, count]);

  function apply(next: number[] | null) {
    live.current = next;
    setCols(next);
  }

  /** Moves the edge after column `i` by `dx` px, taking it from the next column, from the widths the table has right now. */
  function nudge(i: number, dx: number, start?: number[]) {
    const el = table.current;
    if (!el) return;
    const heads = [...el.querySelectorAll("thead th")] as HTMLElement[];
    const px = start ?? heads.map((h) => h.getBoundingClientRect().width);
    const total = px.reduce((a, b) => a + b, 0);
    const mins = minPx.slice();
    for (const { column, selector } of fit ?? []) {
      const needed = el.querySelector<HTMLElement>(selector);
      if (needed) mins[column] = Math.max(mins[column], needed.scrollWidth + 32);
    }
    const pair = px[i] + px[i + 1];
    const left = Math.min(Math.max(px[i] + dx, mins[i]), pair - mins[i + 1]);
    const next = px.slice();
    next[i] = left;
    next[i + 1] = pair - left;
    const shares = next.map((n) => n / total);
    apply(shares);
    return shares;
  }

  function reset() {
    apply(null);
    save(storageKey, null);
  }

  function grip(i: number) {
    return {
      onPointerDown(e: PointerEvent<HTMLElement>) {
        if (e.button !== 0) return;
        e.preventDefault();
        e.currentTarget.setPointerCapture(e.pointerId);
        drag.current = { x: e.clientX, widths: [...(table.current?.querySelectorAll("thead th") ?? [])].map((h) => h.getBoundingClientRect().width) };
      },
      onPointerMove(e: PointerEvent<HTMLElement>) {
        if (e.currentTarget.hasPointerCapture(e.pointerId)) nudge(i, e.clientX - drag.current.x, drag.current.widths);
      },
      onPointerUp(e: PointerEvent<HTMLElement>) {
        if (e.currentTarget.hasPointerCapture(e.pointerId)) {
          e.currentTarget.releasePointerCapture(e.pointerId);
          save(storageKey, live.current);
        }
      },
      onDoubleClick: reset,
      onKeyDown(e: KeyboardEvent<HTMLElement>) {
        const step = e.shiftKey ? 48 : 16;
        if (e.key === "ArrowLeft" || e.key === "ArrowRight") {
          e.preventDefault();
          nudge(i, e.key === "ArrowLeft" ? -step : step);
          save(storageKey, live.current);
        } else if (e.key === "Escape" || e.key === "Home") {
          reset();
        }
      },
    };
  }

  return { cols, grip };
}

/** The tick at the right edge of a header cell. Drag it, use the arrow keys, or double-click to put the widths back. */
export function ColumnGrip({ label, ...handlers }: { label: string } & ReturnType<ReturnType<typeof useResizableColumns>["grip"]>) {
  return (
    <span className="col-grip" role="separator" aria-orientation="vertical" aria-label={`Resize ${label} column`} title="Drag to resize, double-click to reset" tabIndex={0} {...handlers} />
  );
}
