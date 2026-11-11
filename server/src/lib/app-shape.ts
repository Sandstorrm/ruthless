// Every app gets its own outline, made from its package name, so the same app looks the same everywhere.
// It shows as a clip-path polygon with a fixed number of points, which lets the browser morph a circle into it.

const POINTS = 48;

function hash(text: string): number {
  let h = 2166136261;
  for (const c of text) h = Math.imul(h ^ c.charCodeAt(0), 16777619);
  return h >>> 0;
}

function random(seed: number) {
  return () => {
    seed = (seed + 0x6d2b79f5) | 0;
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

export interface AppShape {
  /** A CSS `polygon(...)` with 48 points. */
  polygon: string;
  /** A small tilt in degrees, so even similar outlines do not line up. */
  tilt: number;
}

const cache = new Map<string, AppShape>();

export function appShape(id: string): AppShape {
  let shape = cache.get(id);
  if (!shape) {
    const next = random(hash(id));
    const lobes = 3 + Math.floor(next() * 9);
    const depth = 0.1 + next() * 0.16;
    const phase = next() * 2 * Math.PI;
    const other = 2 + Math.floor(next() * 2);
    const otherDepth = next() * 0.1;
    const otherPhase = next() * 2 * Math.PI;
    const radii = Array.from({ length: POINTS }, (_, i) => {
      const a = (i / POINTS) * 2 * Math.PI;
      return 1 + depth * Math.cos(lobes * a + phase) + otherDepth * Math.cos(other * a + otherPhase);
    });
    const max = Math.max(...radii);
    const points = radii.map((r, i) => {
      const a = (i / POINTS) * 2 * Math.PI;
      const d = (r / max) * 50;
      return `${(50 + d * Math.cos(a)).toFixed(1)}% ${(50 + d * Math.sin(a)).toFixed(1)}%`;
    });
    shape = { polygon: `polygon(${points.join(",")})`, tilt: Math.round((next() - 0.5) * 24) };
    cache.set(id, shape);
  }
  return shape;
}
