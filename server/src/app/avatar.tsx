import { LOBED_SHAPES, lobedFor } from "@/lib/avatar-shapes";

const PATHS = LOBED_SHAPES.map(({ n, amp, base }) => {
  const points = Array.from({ length: 180 }, (_, i) => {
    const a = (i / 180) * 2 * Math.PI;
    const r = 50 * base * (1 + amp * Math.cos(n * a));
    return `${(50 + r * Math.cos(a)).toFixed(1)},${(50 + r * Math.sin(a)).toFixed(1)}`;
  });
  return `M${points.join("L")}Z`;
});

/** A User's initial on a lobed shape that differs per name, so cards are easy to tell apart. */
export function Avatar({ name }: { name: string }) {
  return (
    <span className="avatar" aria-hidden="true">
      <svg viewBox="0 0 100 100"><path d={PATHS[LOBED_SHAPES.indexOf(lobedFor(name))]} /></svg>
      <span>{name.trim().charAt(0).toUpperCase()}</span>
    </span>
  );
}
