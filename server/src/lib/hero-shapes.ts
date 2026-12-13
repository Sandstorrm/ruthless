// The animated shapes behind each page header. Each page has its own: a gear for Settings, a house for Home and so
// on. A shape is a radial outline (distance from the center at every angle) plus optional cut-outs. Every frame of
// the animation blends that outline with a wobbling blob, so it reads as a blob that is trying to be the shape.
import { lobedFor } from "./avatar-shapes";

type Pt = [number, number];
type Radial = (angle: number) => number;
interface Shape {
  center: Pt;
  radius: Radial;
  holes: { center: Pt; radius: Radial }[];
  /** Further solid outlines laid over the first, for what no single ray from one point can trace (a music note). */
  parts?: { center: Pt; radius: Radial }[];
  motion: "spin" | "rock";
}

export type HeroKind = "home" | "policy" | "logs" | "settings" | "user" | "login";
export interface HeroBlob {
  /** Path data for each frame; the animation loops back to the first. */
  frames: string[];
  motion: "spin" | "rock";
  /** `nonzero` for a shape made of overlapping parts; the rest use `evenodd`, which cuts their holes. */
  fillRule?: "nonzero";
}

/** How far a ray from `c` at `angle` travels before it leaves the polygon (the polygon must be star-shaped about `c`). */
function rayRadius(poly: Pt[], c: Pt, angle: number): number {
  const dx = Math.cos(angle);
  const dy = Math.sin(angle);
  let best = 0;
  for (let i = 0; i < poly.length; i++) {
    const [px, py] = poly[i];
    const [qx, qy] = poly[(i + 1) % poly.length];
    const ex = qx - px;
    const ey = qy - py;
    const denom = dx * ey - dy * ex;
    if (Math.abs(denom) < 1e-9) continue;
    const t = ((px - c[0]) * ey - (py - c[1]) * ex) / denom;
    const u = ((px - c[0]) * dy - (py - c[1]) * dx) / denom;
    if (t > 0 && u >= 0 && u <= 1) best = Math.max(best, t);
  }
  return best;
}

const polar = (poly: Pt[], c: Pt = [50, 50]): Radial => (a) => rayRadius(poly, c, a);
const rect = (x1: number, y1: number, x2: number, y2: number): Pt[] => [[x1, y1], [x2, y1], [x2, y2], [x1, y2]];
const center = (poly: Pt[]): Pt => [poly.reduce((s, p) => s + p[0], 0) / poly.length, poly.reduce((s, p) => s + p[1], 0) / poly.length];
const hole = (poly: Pt[]) => ({ center: center(poly), radius: polar(poly, center(poly)) });
const round = (r: number) => ({ center: [50, 50] as Pt, radius: () => r });

function gear(teeth: number, outer: number, root: number, holeR: number): Shape {
  const pitch = (2 * Math.PI) / teeth;
  const poly: Pt[] = [];
  const at = (r: number, a: number): Pt => [50 + r * Math.cos(a), 50 + r * Math.sin(a)];
  for (let i = 0; i < teeth; i++) {
    const a = i * pitch;
    poly.push(at(root, a - 0.3 * pitch), at(outer, a - 0.16 * pitch), at(outer, a + 0.16 * pitch), at(root, a + 0.3 * pitch), at(root, a + 0.5 * pitch));
  }
  return { center: [50, 50], radius: polar(poly), holes: [round(holeR)], motion: "spin" };
}

function sparkle(): Shape {
  const poly: Pt[] = Array.from({ length: 8 }, (_, i) => {
    const r = i % 2 === 0 ? 47 : 15;
    const a = (i * Math.PI) / 4 - Math.PI / 2;
    return [50 + r * Math.cos(a), 50 + r * Math.sin(a)];
  });
  return { center: [50, 50], radius: polar(poly), holes: [], motion: "spin" };
}

const SHAPES: Record<string, () => Shape> = {
  gear: () => gear(8, 47, 36, 15),
  smallGear: () => gear(6, 47, 35, 12),
  sparkle,
  house: () => ({
    center: [50, 52],
    radius: polar([[50, 6], [96, 50], [84, 50], [84, 92], [16, 92], [16, 50], [4, 50]], [50, 52]),
    holes: [hole([[42, 80], [42, 66], [46, 60], [54, 60], [58, 66], [58, 80]])],
    motion: "rock",
  }),
  shield: () => ({
    center: [50, 50],
    radius: polar([[50, 4], [84, 14], [90, 16], [88, 46], [82, 66], [68, 82], [50, 96], [32, 82], [18, 66], [12, 46], [10, 16], [16, 14]]),
    holes: [{ center: [50, 44], radius: () => 9 }],
    motion: "rock",
  }),
  document: () => ({
    center: [53, 50],
    radius: polar([[24, 6], [62, 6], [82, 26], [82, 94], [24, 94]], [53, 50]),
    holes: [hole(rect(34, 44, 72, 50)), hole(rect(34, 58, 72, 64)), hole(rect(34, 72, 60, 78))],
    motion: "rock",
  }),
  lock: () => ({
    center: [50, 50],
    radius: polar([[18, 94], [18, 44], [26, 44], [26, 32], [32, 16], [50, 6], [68, 16], [74, 32], [74, 44], [82, 44], [82, 94]]),
    holes: [hole([[36, 44], [36, 32], [40, 22], [50, 17], [60, 22], [64, 32], [64, 44]]), { center: [50, 70], radius: () => 7 }],
    motion: "rock",
  }),
  clock: () => ({
    center: [50, 50],
    radius: () => 46,
    holes: [hole(rect(47, 22, 53, 48)), hole(rect(55, 47, 74, 53))],
    motion: "rock",
  }),
};

/** A rectangle with round corners, as points going round from its top edge. */
function rounded(x1: number, y1: number, x2: number, y2: number, r: number): Pt[] {
  const corner = (cx: number, cy: number, from: number): Pt[] =>
    Array.from({ length: 7 }, (_, i) => [cx + r * Math.cos(from + (i / 6) * (Math.PI / 2)), cy + r * Math.sin(from + (i / 6) * (Math.PI / 2))]);
  return [...corner(x2 - r, y1 + r, -Math.PI / 2), ...corner(x2 - r, y2 - r, 0), ...corner(x1 + r, y2 - r, Math.PI / 2), ...corner(x1 + r, y1 + r, Math.PI)];
}
const dot = (x: number, y: number, r: number) => ({ center: [x, y] as Pt, radius: () => r });
/** A tilted oval, seen from its own middle. */
const oval = (center: Pt, rx: number, ry: number, tilt: number) => ({ center, radius: (a: number) => 1 / Math.hypot(Math.cos(a - tilt) / rx, Math.sin(a - tilt) / ry) });

/** A rounded box with a tail put into its bottom edge, left of the middle (after the two right-hand corners of seven points). */
const BUBBLE: Pt[] = (() => {
  const box = rounded(5, 10, 95, 72, 24);
  return [...box.slice(0, 14), [46, 72], [17, 93], [27, 72], ...box.slice(14)];
})();

/** What drifts in the device popup's empty live box: what a device is used for. */
const LIVE: (() => Shape)[] = [
  // A game controller: a d-pad and two buttons.
  () => ({
    center: [50, 45],
    radius: polar([[22, 24], [40, 22], [60, 22], [78, 24], [88, 32], [93, 48], [96, 66], [93, 76], [86, 80], [78, 78], [70, 70], [62, 62], [38, 62], [30, 70], [22, 78], [14, 80], [7, 76], [4, 66], [7, 48], [12, 32]], [50, 45]),
    holes: [hole([[25.5, 30], [34.5, 30], [34.5, 38.5], [43, 38.5], [43, 47.5], [34.5, 47.5], [34.5, 56], [25.5, 56], [25.5, 47.5], [17, 47.5], [17, 38.5], [25.5, 38.5]]), dot(65, 48, 6.5), dot(76, 36, 6.5)],
    motion: "rock",
  }),
  // A video play badge.
  () => ({ center: [50, 50], radius: polar(rounded(4, 17, 96, 83, 22)), holes: [hole([[39, 32], [70, 50], [39, 68]])], motion: "rock" }),
  // A music note: stem and flag, and the head laid over the foot of the stem.
  () => ({
    center: [52, 19],
    radius: polar([[44, 8], [60, 8], [77, 17], [87, 32], [86, 50], [78, 38], [70, 34], [60, 32], [60, 76], [44, 76]], [52, 19]),
    parts: [oval([40, 76], 21, 16, -0.4)],
    holes: [],
    motion: "rock",
  }),
  // A chat bubble with its tail and three dots.
  () => ({
    center: [50, 42],
    radius: polar(BUBBLE, [50, 42]),
    holes: [dot(30, 41, 7), dot(50, 41, 7), dot(70, 41, 7)],
    motion: "rock",
  }),
];

const lobed = (name: string): Shape => {
  const { n, amp, base } = lobedFor(name);
  return { center: [50, 50], radius: (a) => 50 * base * (1 + amp * Math.cos(n * a)), holes: [], motion: "spin" };
};

/** The big and the small shape for each page. */
const PAIRS: Record<Exclude<HeroKind, "user">, [string, string]> = {
  home: ["house", "sparkle"],
  policy: ["shield", "lock"],
  logs: ["document", "clock"],
  settings: ["gear", "smallGear"],
  login: ["lock", "shield"],
};

const OUTLINE_POINTS = 96;
const HOLE_POINTS = 28;
/** How much of each frame is the shape; the rest is blob. */
const SHAPE_SHARE = [0.62, 0.88, 0.7, 0.95, 0.76];

function mulberry32(seed: number) {
  return () => {
    seed = (seed + 0x6d2b79f5) | 0;
    let t = Math.imul(seed ^ (seed >>> 15), 1 | seed);
    t = (t + Math.imul(t ^ (t >>> 7), 61 | t)) ^ t;
    return ((t ^ (t >>> 14)) >>> 0) / 4294967296;
  };
}

function frames(shape: Shape, seed: number): string[] {
  const rand = mulberry32(seed);
  const meanOf = (r: Radial) => Array.from({ length: 48 }, (_, i) => r((i / 48) * 2 * Math.PI)).reduce((s, v) => s + v, 0) / 48;
  const outlineMean = meanOf(shape.radius);
  const holeMeans = shape.holes.map((h) => meanOf(h.radius));
  return SHAPE_SHARE.map((share) => {
    // Three wobbles of different frequency, new phases every frame.
    const wobble = [2, 3, 5].map((k, i) => ({ k, amp: [0.07, 0.05, 0.03][i], phase: rand() * 2 * Math.PI }));
    const wob = (a: number) => 1 + wobble.reduce((s, w) => s + w.amp * Math.cos(w.k * a + w.phase), 0);
    const ring = (c: Pt, r: Radial, mean: number, count: number, wobbliness: number) => {
      const pts = Array.from({ length: count }, (_, i) => {
        const a = (i / count) * 2 * Math.PI;
        const radius = (share * r(a) + (1 - share) * mean) * (1 + (wob(a) - 1) * wobbliness);
        return `${(c[0] + radius * Math.cos(a)).toFixed(1)},${(c[1] + radius * Math.sin(a)).toFixed(1)}`;
      });
      return `M${pts.join("L")}Z`;
    };
    return [
      ring(shape.center, shape.radius, outlineMean, OUTLINE_POINTS, 1),
      // Parts wobble less, so they stay joined.
      ...(shape.parts ?? []).map((p) => ring(p.center, p.radius, meanOf(p.radius), HOLE_POINTS, 0.5)),
      ...shape.holes.map((h, i) => ring(h.center, h.radius, holeMeans[i], HOLE_POINTS, 0.8)),
    ].join("");
  });
}

/** The four in the empty live box, made the same way as the header shapes. */
export function liveBlobs(): HeroBlob[] {
  return LIVE.map((make, i) => {
    const shape = make();
    return { frames: frames(shape, 41 + i * 101), motion: shape.motion, fillRule: shape.parts && "nonzero" };
  });
}

/** The two animated shapes for a page. `seed` text makes a User's page use their own avatar shape. */
export function heroBlobs(kind: HeroKind, seed = ""): { big: HeroBlob; small: HeroBlob } {
  const hash = [...(kind + seed)].reduce((h, c) => (h * 31 + c.charCodeAt(0)) | 0, 7);
  const [bigName, smallName] = kind === "user" ? ["lobed", "sparkle"] : PAIRS[kind];
  const make = (name: string): Shape => (name === "lobed" ? lobed(seed) : SHAPES[name]());
  const big = make(bigName);
  const small = make(smallName);
  return { big: { frames: frames(big, hash), motion: big.motion }, small: { frames: frames(small, hash + 101), motion: small.motion } };
}
