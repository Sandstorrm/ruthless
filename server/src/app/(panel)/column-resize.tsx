"use client";
import { useEffect, useRef, useState, type KeyboardEvent, type PointerEvent, type RefObject } from "react";

const STORAGE_KEY = "ruthless.appColumns";
/** Narrowest each column may get, in px: App, Access (raised to what its buttons need), Timers. */
const MIN_PX = [140, 280, 110];

function readSaved(count: number): number[] | null {
  try {
    const v = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? "null");
    return Array.isArray(v) && v.length === count && v.every((n) => typeof n === "number" && n > 0.02) ? v : null;
  } catch {
    return null;
  }
}

function save(cols: number[] | null) {
  try {
    if (cols) localStorage.setItem(STORAGE_KEY, JSON.stringify(cols));
    else localStorage.removeItem(STORAGE_KEY);
  } catch {
    /* Storage can be blocked; the widths then last until the page is left. */
  }
}

/**
 * Column widths the user can drag, kept as shares of the table so they follow the window.
 * `null` means the table lays itself out. Only the wide layout uses them: narrow screens turn rows into cards.
 */
export function useResizableColumns(table: RefObject<HTMLTableElement | null>, count: number) {
  const [cols, setCols] = useState<number[] | null>(null);
  const live = useRef<number[] | null>(null);
  /** Where the drag in progress began. A ref, because every render makes new handlers. */
  const drag = useRef<{ x: number; widths: number[] }>({ x: 0, widths: [] });

  useEffect(() => {
    const saved = readSaved(count);
    live.current = saved;
    setCols(saved);
  }, [count]);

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
    const needed = el.querySelector<HTMLElement>(".c-choice .segmented");
    const mins = MIN_PX.slice(0, count);
    if (needed) mins[1] = Math.max(mins[1], needed.scrollWidth + 32);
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
    save(null);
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
          save(live.current);
        }
      },
      onDoubleClick: reset,
      onKeyDown(e: KeyboardEvent<HTMLElement>) {
        const step = e.shiftKey ? 48 : 16;
        if (e.key === "ArrowLeft" || e.key === "ArrowRight") {
          e.preventDefault();
          nudge(i, e.key === "ArrowLeft" ? -step : step);
          save(live.current);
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
