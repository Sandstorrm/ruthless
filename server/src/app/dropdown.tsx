"use client";
import { useId, useRef, useState, type KeyboardEvent } from "react";
import { Icon } from "./icons";

export interface DropdownOption<T extends string> {
  value: T;
  label: string;
}

/** `pill`: a filled button, for rows of settings. `outlined`: an outlined box like a text field. `field`: a text-field-sized box with its label above the value. */
export type DropdownVariant = "pill" | "outlined" | "field";

/**
 * The panel's dropdown. Its menu is drawn by the page, so it looks the same in every browser: a native select can only be
 * styled closed in Firefox (the open list is the operating system's), and Chrome's styled one exists nowhere else. The
 * menu is a popover: it sits above everything, including a modal dialog, closes on an outside click or Escape, and hands
 * focus back to the button. Arrow keys, Home, End, typing the start of an option, and Enter or Space work as on a select.
 *
 * Controlled (`value` and `onChange`) or not (`defaultValue`). With a `name` it also holds a hidden input, so it takes
 * part in a form; `submitOnChange` then sends that form when an option is picked (the filters on the Logs page).
 */
export function Dropdown<T extends string>({ value, defaultValue, options, onChange, label, name, submitOnChange, clears, disabled, variant = "pill", className }: {
  value?: T;
  defaultValue?: T;
  options: DropdownOption<T>[];
  onChange?: (value: T) => void;
  /** What the dropdown is for. Screen readers say it, and the `field` variant shows it above the value. */
  label: string;
  name?: string;
  submitOnChange?: boolean;
  /** Names of other fields of the form that this choice makes meaningless (the Device filter, once the User changes). They are emptied before the form is sent. */
  clears?: string[];
  disabled?: boolean;
  variant?: DropdownVariant;
  className?: string;
}) {
  const id = useId();
  const trigger = useRef<HTMLButtonElement>(null);
  const menu = useRef<HTMLUListElement>(null);
  const hidden = useRef<HTMLInputElement>(null);
  const typed = useRef({ text: "", at: 0 });
  const [open, setOpen] = useState(false);
  const [own, setOwn] = useState<T | undefined>(defaultValue ?? options[0]?.value);
  const shown = value ?? own;
  const current = options.find((o) => o.value === shown);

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

  const items = () => [...(menu.current?.querySelectorAll<HTMLElement>('[role="option"]') ?? [])];

  function choose(next: T) {
    menu.current?.hidePopover();
    if (next === shown) return;
    if (value === undefined) setOwn(next);
    if (hidden.current) hidden.current.value = next; // Before the form is sent; the re-render would only say the same.
    onChange?.(next);
    const form = hidden.current?.form;
    if (form) for (const field of clears ?? []) { const el = form.elements.namedItem(field); if (el instanceof HTMLInputElement) el.value = ""; }
    if (submitOnChange) form?.requestSubmit();
  }

  function keys(e: KeyboardEvent) {
    const all = items();
    const at = all.indexOf(document.activeElement as HTMLElement);
    const go = (i: number) => { e.preventDefault(); all[(i + all.length) % all.length]?.focus(); };
    if (e.key === "ArrowDown") go(at + 1);
    else if (e.key === "ArrowUp") go(at - 1);
    else if (e.key === "Home") go(0);
    else if (e.key === "End") go(all.length - 1);
    else if ((e.key === "Enter" || e.key === " ") && at >= 0) { e.preventDefault(); all[at].click(); }
    else if (e.key.length === 1 && !e.ctrlKey && !e.metaKey && !e.altKey) {
      // Typing the start of an option jumps to it; a pause of over a second starts the word again.
      const now = Date.now();
      typed.current = { text: (now - typed.current.at > 1000 ? "" : typed.current.text) + e.key.toLowerCase(), at: now };
      const hit = all.find((o) => o.textContent?.trim().toLowerCase().startsWith(typed.current.text));
      if (hit) { e.preventDefault(); hit.focus(); }
    }
  }

  const button = (
    <button
      ref={trigger} type="button" className={["dd-trigger", variant === "outlined" && "dd-outlined", variant === "field" && "dd-box", className].filter(Boolean).join(" ")} disabled={disabled} popoverTarget={id}
      aria-haspopup="listbox" aria-expanded={open} aria-label={`${label}: ${current?.label ?? ""}`}
      onKeyDown={(e) => { if (e.key === "ArrowDown" || e.key === "ArrowUp") { e.preventDefault(); menu.current?.showPopover(); } }}
    >
      <span>{current?.label ?? ""}</span>
      <Icon name="down" />
    </button>
  );

  return (
    <>
      {variant === "field" ? <div className={["dd-field", className].filter(Boolean).join(" ")}><span className="dd-field-label">{label}</span>{button}</div> : button}
      {name && <input ref={hidden} type="hidden" name={name} value={shown ?? ""} readOnly />}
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
          <li key={o.value} role="option" tabIndex={-1} aria-selected={o.value === shown} className="dd-option" onClick={() => choose(o.value)}>
            <span>{o.label}</span>
            <Icon name="check" />
          </li>
        ))}
      </ul>
    </>
  );
}
