import { useMemo } from "react";
import { encode } from "uqr";

const MARGIN = 2; // Modules of quiet zone inside the drawing. The tile's padding adds to it.

/** A rounded rectangle as a path, so a whole code is a handful of path elements. */
function round(x: number, y: number, w: number, h: number, radius: number): string {
  const r = Math.min(radius, w / 2, h / 2); // A negative side length would write "--" into the path.
  return `M${x + r} ${y}h${w - 2 * r}a${r} ${r} 0 0 1 ${r} ${r}v${h - 2 * r}a${r} ${r} 0 0 1-${r} ${r}h-${w - 2 * r}a${r} ${r} 0 0 1-${r}-${r}v-${h - 2 * r}a${r} ${r} 0 0 1 ${r}-${r}z`;
}

/**
 * A QR code with round dots and a rounded eye in each corner, drawn in the theme's colors. The dots stay dark on a light tile, and the corner squares stay nearly square, because stronger rounding stopped a decoder (OpenCV) reading it.
 * `plain` draws square modules at the lowest error correction instead: a code that is long and dense, like the setup wizard's, which a phone's setup camera has to read.
 */
export function QrCode({ text, label, plain = false }: { text: string; label: string; plain?: boolean }) {
  const { size, dots, finders, eyes } = useMemo(() => {
    const { data, size } = encode(text, { border: 0, ecc: plain ? "L" : "M" });
    if (plain) {
      let dots = "";
      data.forEach((row, y) => row.forEach((on, x) => { if (on) dots += `M${x + MARGIN} ${y + MARGIN}h1v1h-1z`; }));
      return { size, dots, finders: "", eyes: "" };
    }
    const inFinder = (x: number, y: number) => [[0, 0], [size - 7, 0], [0, size - 7]].some(([fx, fy]) => x >= fx && x < fx + 7 && y >= fy && y < fy + 7);
    let dots = "";
    data.forEach((row, y) => row.forEach((on, x) => {
      if (on && !inFinder(x, y)) dots += round(x + MARGIN + 0.05, y + MARGIN + 0.05, 0.9, 0.9, 0.42);
    }));
    // Each finder is a ring (even-odd, so the middle is open) with a rounded block in the middle.
    const corners = [[0, 0], [size - 7, 0], [0, size - 7]].map(([x, y]) => [x + MARGIN, y + MARGIN]);
    const finders = corners.map(([x, y]) => round(x, y, 7, 7, 0.6) + round(x + 1, y + 1, 5, 5, 0.3)).join("");
    const eyes = corners.map(([x, y]) => round(x + 2, y + 2, 3, 3, 0.5)).join("");
    return { size, dots, finders, eyes };
  }, [text, plain]);
  const total = size + 2 * MARGIN;
  return (
    <div className={plain ? "qr plain" : "qr"} role="img" aria-label={label}>
      <svg viewBox={`0 0 ${total} ${total}`} shapeRendering="geometricPrecision">
        <path d={dots} className="qr-dots" />
        <path d={finders} className="qr-dots" fillRule="evenodd" />
        <path d={eyes} className="qr-eyes" />
      </svg>
    </div>
  );
}
