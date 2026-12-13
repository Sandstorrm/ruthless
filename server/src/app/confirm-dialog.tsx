"use client";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { placeInPage, TYPED } from "./in-page-popup";
import { EXIT_MS } from "./linger";
import { useScrollEdges } from "./scroll-edges";
import { useStillPage } from "./still-page";

/**
 * A modal sheet. The native <dialog> gives focus trapping and Escape for free. One may be opened inside another, on top of
 * it: React bubbles `cancel`, so each answers only its own. Closing it (`open` false) plays it out before it goes.
 */
export function Modal({ open, title, header, children, onClose, wide, className }: { className?: string; open: boolean; title: string; /** Replaces the plain heading, for a dialog with a header of its own. `title` still names the dialog. */ header?: ReactNode; children: ReactNode; onClose: () => void; wide?: boolean }) {
  const ref = useRef<HTMLDialogElement>(null);
  const body = useScrollEdges<HTMLDivElement>();
  // There from opening until it has left. Its owner has usually emptied it by the time it leaves, so what it showed last
  // while open is what goes.
  const [there, setThere] = useState(open);
  if (open && !there) setThere(true);
  const now = { title, header, children, wide, className };
  const last = useRef(now);
  if (open) last.current = now;
  const shown = open || !there ? now : last.current;

  useStillPage(there);
  // Before the effect that opens it.
  useEffect(() => (there && ref.current ? placeInPage(ref.current) : undefined), [there]);
  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open) {
      if (dialog.open) return; // Opened again while it was leaving.
      dialog.showModal();
      // showModal() focuses the first control, usually the X, which then wears an outline on a touch screen. Unless that is
      // a field to type in, the popup itself takes the focus; Tab still goes to the first control.
      const first = document.activeElement;
      if (first && first !== dialog && dialog.contains(first) && !first.matches("input:not([type=radio]):not([type=checkbox]), textarea, select")) dialog.focus();
      return;
    }
    if (!dialog.open) return;
    const field = document.activeElement;
    if (field instanceof HTMLElement && dialog.contains(field) && field.matches(TYPED)) field.blur(); // The keyboard leaves with it.
    dialog.dataset.closing = "";
    const gone = setTimeout(() => { dialog.close(); delete dialog.dataset.closing; setThere(false); }, EXIT_MS);
    return () => {
      clearTimeout(gone);
      delete dialog.dataset.closing;
    };
  }, [open]);
  return (
    <dialog ref={ref} tabIndex={-1} aria-label={shown.header ? shown.title : undefined} className={[shown.wide && "wide", shown.className].filter(Boolean).join(" ") || undefined} onCancel={(e) => { if (e.target !== ref.current) return; e.preventDefault(); onClose(); }} onClick={(e) => { if (e.target === ref.current) onClose(); }}>
      {/* A header of the caller's own comes with its own scrolling body; a plain popup keeps its heading and scrolls the rest. */}
      {shown.header ?? <h2>{shown.title}</h2>}
      {shown.header ? shown.children : <div className="modal-body scrolls" ref={body}>{shown.children}</div>}
    </dialog>
  );
}

export function ConfirmDialog({ open, title, children, confirmLabel, busy, onConfirm, onCancel }: {
  open: boolean;
  title: string;
  children: ReactNode;
  confirmLabel: string;
  busy?: boolean;
  onConfirm: () => void;
  onCancel: () => void;
}) {
  return (
    <Modal open={open} title={title} onClose={onCancel}>
      {children}
      <div className="card-actions">
        <button type="button" className="link" onClick={onCancel}>Cancel</button>
        <button type="button" className="danger solid" disabled={busy} onClick={onConfirm}>{confirmLabel}</button>
      </div>
    </Modal>
  );
}
