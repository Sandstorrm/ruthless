"use client";
import { useId, useRef, useState } from "react";
import { Icon } from "./icons";

export interface DropdownOption<T extends string> {
  value: T;
  label: string;
}

/**
 * A dropdown whose menu is drawn by the page, so it looks the same in every browser. A native select can only be styled
 * when closed in Firefox (the open list is the operating system's), and Chrome's styled one is not available elsewhere.
 * The menu is a popover: it sits above everything, including a modal dialog, closes on an outside click or Escape, and
 * hands focus back to the button. Arrow keys, Home, End and Enter or Space work as they do on a select.
 */
export function Dropdown<T extends string>({ value, options, onChange, label, disabled }: {
  value: T;
  options: DropdownOption<T>[];
  onChange: (value: T) => void;
  /** What the dropdown is for, for screen readers. */
  label: string;
  disabled?: boolean;
}) {
  const id = useId();
  const trigger = useRef<HTMLButtonElement>(null);
  const menu = useRef<HTMLUListElement>(null);
  const [open, setOpen] = useState(false);
  const current = options.find((o) => o.value === value);

  /** Places the menu under the button, or above it when there is not room below. Runs just before it shows. */
  function place() {
    const button = trigger.current;
    const list = menu.current;
    if (!button || !list) return;
    const r = button.getBoundingClientRect();
    const wanted = Math.min(options.length * 42 + 16, window.innerHeight * 0.6);
    const above = window.innerHeight - r.bottom < wanted + 12 && r.top > window.innerHeight - r.bottom;
    list.style.minWidth = `${r.width}px`;
    list.style.left = `${Math.max(8, Math.min(r.left, window.innerWidth - r.width - 8))}px`;
    list.style.top = above ? "auto" : `${r.bottom + 6}px`;
    list.style.bottom = above ? `${window.innerHeight - r.top + 6}px` : "auto";
    list.style.transformOrigin = above ? "bottom" : "top";
  }

  function items(): HTMLElement[] {
    return [...(menu.current?.querySelectorAll<HTMLElement>('[role="option"]') ?? [])];
  }

  function choose(next: T) {
    menu.current?.hidePopover();
    if (next !== value) onChange(next);
  }

  function keys(e: React.KeyboardEvent) {
    const all = items();
    const at = all.indexOf(document.activeElement as HTMLElement);
    const go = (i: number) => { e.preventDefault(); all[(i + all.length) % all.length]?.focus(); };
    if (e.key === "ArrowDown") go(at + 1);
    else if (e.key === "ArrowUp") go(at - 1);
    else if (e.key === "Home") go(0);
    else if (e.key === "End") go(all.length - 1);
    else if ((e.key === "Enter" || e.key === " ") && at >= 0) { e.preventDefault(); all[at].click(); }
  }

  return (
    <>
      <button
        ref={trigger} type="button" className="dd-trigger" disabled={disabled} popoverTarget={id} aria-haspopup="listbox" aria-expanded={open} aria-label={`${label}: ${current?.label ?? ""}`}
        onKeyDown={(e) => { if (e.key === "ArrowDown" || e.key === "ArrowUp") { e.preventDefault(); menu.current?.showPopover(); } }}
      >
        <span>{current?.label ?? ""}</span>
        <Icon name="down" />
      </button>
      <ul
        id={id} ref={menu} className="dd-menu" role="listbox" aria-label={label} popover="auto" onKeyDown={keys}
        onBeforeToggle={(e) => { if ((e as unknown as { newState: string }).newState === "open") place(); }}
        onToggle={(e) => {
          const isOpen = (e as unknown as { newState: string }).newState === "open";
          setOpen(isOpen);
          // The chosen option gets the focus, so the arrow keys start from it.
          if (isOpen) (items().find((i) => i.getAttribute("aria-selected") === "true") ?? items()[0])?.focus();
        }}
      >
        {options.map((o) => (
          <li key={o.value} role="option" tabIndex={-1} aria-selected={o.value === value} className="dd-option" onClick={() => choose(o.value)}>
            <span>{o.label}</span>
            <Icon name="check" />
          </li>
        ))}
      </ul>
    </>
  );
}
