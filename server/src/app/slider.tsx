"use client";
import { useState } from "react";

/**
 * A Material 3 Expressive slider: a thick track in two parts with a gap either side of a tall, thin handle, rounded at the
 * outer ends and squarer where the parts meet, with a dot at each end of the track and a bubble that shows the value
 * while it is held or has the keyboard focus. The drawing is the page's; underneath it is a real range input spread over
 * the whole slider and made invisible, so pointer, touch, arrow keys, Home and End, and screen readers all work as for any slider.
 */
export function Slider({ value, min, max, step = 1, onChange, label, disabled, format = String }: {
  value: number;
  min: number;
  max: number;
  step?: number;
  onChange: (value: number) => void;
  label: string;
  disabled?: boolean;
  /** The text in the bubble. */
  format?: (value: number) => string;
}) {
  const [held, setHeld] = useState(false);
  const fraction = max > min ? Math.min(1, Math.max(0, (value - min) / (max - min))) : 0;
  return (
    <div className="m3-slider" data-held={held || undefined} data-disabled={disabled || undefined} style={{ "--fraction": fraction } as React.CSSProperties}>
      <div className="m3-track" aria-hidden="true">
        <span className="m3-active" />
        <span className="m3-handle"><span className="m3-bubble">{format(value)}</span></span>
        <span className="m3-inactive" />
      </div>
      <input
        type="range" min={min} max={max} step={step} value={value} disabled={disabled} aria-label={label} aria-valuetext={format(value)}
        onChange={(e) => onChange(Number(e.target.value))}
        onPointerDown={() => setHeld(true)} onPointerUp={() => setHeld(false)} onPointerCancel={() => setHeld(false)} onBlur={() => setHeld(false)}
      />
    </div>
  );
}
