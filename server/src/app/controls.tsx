"use client";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { createPortal } from "react-dom";
import { Icon } from "./icons";
import { SLIDE_OUT_MS, Snackbar, useStickySlot } from "./toast";

interface Option<T extends string> {
  value: T;
  label: string;
  disabled?: boolean;
}

/** A connected button group that works like radio buttons. */
export function Segmented<T extends string>({ name, label, value, options, onChange, compact }: {
  name: string;
  label: string;
  value: T;
  options: Option<T>[];
  onChange: (value: T) => void;
  compact?: boolean;
}) {
  return (
    <div className={compact ? "segmented compact" : "segmented"} role="radiogroup" aria-label={label}>
      {options.map((o) => (
        <label key={o.value}>
          <input type="radio" name={name} value={o.value} checked={value === o.value} disabled={o.disabled} onChange={() => onChange(o.value)} />
          <span>{o.label}</span>
        </label>
      ))}
    </div>
  );
}

/** A labelled settings row with a switch on the right. */
export function SwitchRow({ id, label, hint, checked, disabled, title, onChange }: {
  /** Lets a link such as `/settings#id` find the row and flash it (see `FlashTarget`). */
  id?: string;
  label: ReactNode;
  hint?: ReactNode;
  checked: boolean;
  disabled?: boolean;
  title?: string;
  onChange: (checked: boolean) => void;
}) {
  return (
    <label className="setting" id={id} title={title}>
      <div>
        <strong>{label}</strong>
        {hint && <small>{hint}</small>}
      </div>
      <input type="checkbox" role="switch" checked={checked} disabled={disabled} onChange={(e) => onChange(e.target.checked)} />
    </label>
  );
}

interface SaveBarProps {
  visible: boolean;
  status: "dirty" | "saving" | "error";
  onDiscard: () => void;
  onSave: () => void;
}

/** The unsaved-changes snackbar, drawn at the bottom of the dock under any toasts. It slides in, and slides off again when `visible` goes false (saved, discarded or put back). */
export function SaveBar(props: SaveBarProps) {
  const slot = useStickySlot();
  const [present, setPresent] = useState(props.visible);
  // While it slides off it keeps showing what it showed last.
  const last = useRef(props);
  if (props.visible) last.current = props;
  useEffect(() => {
    if (props.visible) {
      setPresent(true);
      return;
    }
    const timer = setTimeout(() => setPresent(false), SLIDE_OUT_MS);
    return () => clearTimeout(timer);
  }, [props.visible]);
  if (!slot || (!props.visible && !present)) return null;
  const { status, onDiscard, onSave } = last.current;
  const bar = (
    <Snackbar sticky leaving={!props.visible} role="region" aria-label="Unsaved changes">
      <span className="grow">{status === "error" ? <span className="error">Could not save.</span> : status === "saving" ? "Saving…" : "Unsaved changes"}</span>
      <button className="link" onClick={onDiscard} disabled={status === "saving"}>Discard</button>
      <button onClick={onSave} disabled={status === "saving"}>Save</button>
    </Snackbar>
  );
  return createPortal(bar, slot);
}

/** The box that holds a page's filters: the Logs filters and the Policy app filters. A form when it has a `method` (the Logs filters send it), else a plain group. */
export function FilterBar({ method, children }: { method?: "GET"; children: ReactNode }) {
  return method ? <form className="filters" method={method}>{children}</form> : <div className="filters" role="search">{children}</div>;
}

/** The search box of a FilterBar. Controlled with `value` and `onChange` (filters live as you type), or with a `name` and `defaultValue` inside a form. */
export function SearchField({ label, placeholder, name, value, defaultValue, onChange }: {
  label: string;
  placeholder: string;
  name?: string;
  value?: string;
  defaultValue?: string;
  onChange?: (value: string) => void;
}) {
  return (
    <label className="search">
      <Icon name="search" />
      <input type="search" name={name} placeholder={placeholder} aria-label={label} value={value} defaultValue={defaultValue} onChange={onChange && ((e) => onChange(e.target.value))} />
    </label>
  );
}
