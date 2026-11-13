// A nudge for open panels: something the panel shows changed (a tablet docked, a battery reading, a device came online),
// so every open page should read its data again now instead of waiting for its timer. The panel listens on
// `GET /api/admin/events` (server-sent events). Kept on globalThis because Next may load this module more than once.
type Listener = () => void;

const g = globalThis as unknown as { __ruthlessPanelEvents?: Set<Listener> };
const listeners = () => (g.__ruthlessPanelEvents ??= new Set());

/** Calls `fn` on every change until the returned function is called. */
export function onPanelChange(fn: Listener): () => void {
  listeners().add(fn);
  return () => void listeners().delete(fn);
}

/** Says that something the panel shows changed. Cheap: nothing is read here, and a listener that throws is dropped. */
export function notifyPanel(): void {
  for (const fn of [...listeners()]) {
    try {
      fn();
    } catch {
      listeners().delete(fn);
    }
  }
}
