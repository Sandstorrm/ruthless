"use client";
import { useEffect, useRef, type ReactNode } from "react";

/** A modal sheet. The native <dialog> gives focus trapping and Escape for free. One may be opened inside another, on top of it: React bubbles `cancel`, so each answers only its own. */
export function Modal({ open, title, header, children, onClose, wide, className }: { className?: string; open: boolean; title: string; /** Replaces the plain heading, for a dialog with a header of its own. `title` still names the dialog. */ header?: ReactNode; children: ReactNode; onClose: () => void; wide?: boolean }) {
  const ref = useRef<HTMLDialogElement>(null);
  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) dialog.showModal();
    if (!open && dialog.open) dialog.close();
  }, [open]);
  return (
    <dialog ref={ref} aria-label={header ? title : undefined} className={[wide && "wide", className].filter(Boolean).join(" ") || undefined} onCancel={(e) => { if (e.target !== ref.current) return; e.preventDefault(); onClose(); }} onClick={(e) => { if (e.target === ref.current) onClose(); }}>
      {header ?? <h2>{title}</h2>}
      {children}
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
