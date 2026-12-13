"use client";
import { useEffect, useState } from "react";

/** How long a popup takes to leave (globals.css, `pop-out`). */
export const EXIT_MS = 450;

/**
 * [value] while it is set, and for as long as a popup takes to leave after it has gone. For a popup that is only there while
 * it has something to show: keep rendering it from this, with `open` saying whether [value] still is.
 */
export function useLinger<T>(value: T | null): T | null {
  const [kept, setKept] = useState(value);
  if (value !== null && value !== kept) setKept(value);
  useEffect(() => {
    if (value !== null) return;
    const timer = setTimeout(() => setKept(null), EXIT_MS + 50);
    return () => clearTimeout(timer);
  }, [value]);
  return value ?? kept;
}
