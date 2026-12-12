// The panel's color theme, shared by the server (first paint, from a cookie) and the Settings page (live preview).
// Colors are the Material 3 roles generated from one seed color with material-color-utilities.
import { argbFromHex, DynamicScheme, hexFromArgb, Hct, MaterialDynamicColors as M, SchemeExpressive, SchemeFruitSalad, SchemeTonalSpot, SchemeVibrant, TonalPalette } from "@material/material-color-utilities";

export const THEME_COOKIE = "ruthless-theme";

export const MODES = ["system", "light", "dark"] as const;
export type Mode = (typeof MODES)[number];

/** Material's palette styles. Expressive is the default: it shifts hues and keeps chroma high. */
export const STYLES = {
  expressive: { label: "Expressive", scheme: SchemeExpressive },
  vibrant: { label: "Vibrant", scheme: SchemeVibrant },
  playful: { label: "Playful", scheme: SchemeFruitSalad },
  calm: { label: "Calm", scheme: SchemeTonalSpot },
} as const;
export type StyleName = keyof typeof STYLES;

export interface Theme {
  mode: Mode;
  seed: string;
  style: StyleName;
  /** Where the page background and surfaces get their hue. Left out: from the picked color. `source`: from Expressive's own rotated source hue, which is how every color looked before surfaces followed the picked one (green gave navy). */
  neutral?: "source";
}

/** What a browser with no saved theme gets: the "Default" swatch below. */
export const DEFAULT_THEME: Theme = { mode: "system", seed: "#4c9a2a", style: "expressive", neutral: "source" };

export const PRESET_SEEDS: readonly { name: string; seed: string; neutral?: "source" }[] = [
  { name: "Default", seed: "#4c9a2a", neutral: "source" },
  { name: "Violet", seed: "#6750a4" },
  { name: "Blue", seed: "#2f6bd9" },
  { name: "Teal", seed: "#00897b" },
  { name: "Green", seed: "#4c9a2a" },
  { name: "Amber", seed: "#e69100" },
  { name: "Orange", seed: "#e8590c" },
  { name: "Pink", seed: "#d81b72" },
  { name: "Red", seed: "#d32f2f" },
];

/** Reads a stored theme and falls back to the default for anything that is not valid. */
export function parseTheme(raw: string | undefined): Theme {
  try {
    const v = JSON.parse(raw ?? "") as Partial<Theme>;
    const seed = typeof v.seed === "string" && /^#[0-9a-f]{6}$/i.test(v.seed) ? v.seed.toLowerCase() : undefined;
    return {
      mode: MODES.includes(v.mode as Mode) ? (v.mode as Mode) : DEFAULT_THEME.mode,
      style: v.style && v.style in STYLES ? v.style : DEFAULT_THEME.style,
      // The seed and its surface hue are one choice: without a usable seed, both come from the default.
      ...(seed ? { seed, ...(v.neutral === "source" && { neutral: "source" as const }) } : { seed: DEFAULT_THEME.seed, neutral: DEFAULT_THEME.neutral }),
    };
  } catch {
    return DEFAULT_THEME;
  }
}

/**
 * The panel's whole palette, and nothing else may be drawn: the three brand colors with their containers, four surfaces, two text colors
 * and two lines. Status colors (ok, warn, deny) are added below. Anything a screen needs is one of these, or one of them at an opacity.
 */
const ROLES = {
  primary: M.primary, onPrimary: M.onPrimary, primaryContainer: M.primaryContainer, onPrimaryContainer: M.onPrimaryContainer,
  secondary: M.secondary, onSecondary: M.onSecondary, secondaryContainer: M.secondaryContainer, onSecondaryContainer: M.onSecondaryContainer,
  tertiary: M.tertiary, onTertiary: M.onTertiary, tertiaryContainer: M.tertiaryContainer, onTertiaryContainer: M.onTertiaryContainer,
  surface: M.surface, surfaceContainer: M.surfaceContainer, surfaceContainerHigh: M.surfaceContainerHigh, surfaceContainerHighest: M.surfaceContainerHighest,
  onSurface: M.onSurface, onSurfaceVariant: M.onSurfaceVariant,
  outline: M.outline, outlineVariant: M.outlineVariant,
};

const kebab = (s: string) => s.replace(/[A-Z]/g, (c) => "-" + c.toLowerCase());

function declarations(scheme: DynamicScheme, dark: boolean): string {
  const out = Object.entries(ROLES).map(([name, role]) => `--md-${kebab(name)}:${hexFromArgb(role.getArgb(scheme))};`);
  // The status colors are custom roles built the same way, so they keep working in both modes: ok (online, Allow), warn (out of date) and deny (Block, errors, removal).
  const custom = (name: string, hue: number, chroma: number) => {
    const p = TonalPalette.fromHueAndChroma(hue, chroma);
    return `--${name}:${hexFromArgb(p.tone(dark ? 80 : 40))};--${name}-container:${hexFromArgb(p.tone(dark ? 30 : 90))};--on-${name}-container:${hexFromArgb(p.tone(dark ? 90 : 10))};`;
  };
  out.push(custom("ok", 145, 40), custom("warn", 70, 60), custom("deny", 25, 34));
  const tick = hexFromArgb(M.onPrimary.getArgb(scheme)).slice(1);
  out.push(`--check-on-primary:url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 24 24' fill='none' stroke='%23${tick}' stroke-width='3.5' stroke-linecap='round' stroke-linejoin='round'%3E%3Cpath d='m5 12.5 4.5 4.5L19 7.5'/%3E%3C/svg%3E");`);
  return out.join("");
}

/** Expressive rotates the seed's hue, so "violet" would come out teal. Search for the source hue that puts the picked hue on the primary color. */
const sources = new Map<string, Hct>();

function sourceFor(seed: string, style: StyleName): Hct {
  const key = `${seed}|${style}`;
  const cached = sources.get(key);
  if (cached) return cached;
  const source = findSource(seed, style);
  sources.set(key, source);
  return source;
}

function findSource(seed: string, style: StyleName): Hct {
  const picked = Hct.fromInt(argbFromHex(seed));
  if (style !== "expressive") return picked;
  const apart = (a: number, b: number) => Math.abs(((a - b + 540) % 360) - 180);
  let best = picked.hue;
  let bestApart = Infinity;
  for (let hue = 0; hue < 360; hue += 2) {
    const d = apart(new SchemeExpressive(Hct.from(hue, picked.chroma, picked.tone), false, 0).primaryPalette.hue, picked.hue);
    if (d < bestApart) [best, bestApart] = [hue, d];
  }
  return Hct.from(best, picked.chroma, picked.tone);
}

/**
 * The scheme for a seed. Expressive's palettes are rotated away from the source hue (that is the style), and the searched
 * source above puts the *primary* on the picked hue, which leaves the neutral palette, and so the page background and every
 * surface, at a hue 240 degrees away: a blue seed made brown surfaces. The neutrals are therefore tinted from the picked hue
 * itself, with Expressive's own chroma (8 and 12), so the surfaces share the hue of the swatch that was chosen.
 */
function schemeFor(seed: string, style: StyleName, dark: boolean, neutral?: "source"): DynamicScheme {
  const base = new STYLES[style].scheme(sourceFor(seed, style), dark, 0);
  if (style !== "expressive" || neutral === "source") return base;
  const hue = Hct.fromInt(argbFromHex(seed)).hue;
  return new DynamicScheme({
    sourceColorArgb: base.sourceColorArgb, variant: base.variant, contrastLevel: 0, isDark: dark,
    primaryPalette: base.primaryPalette, secondaryPalette: base.secondaryPalette, tertiaryPalette: base.tertiaryPalette,
    neutralPalette: TonalPalette.fromHueAndChroma(hue, 8), neutralVariantPalette: TonalPalette.fromHueAndChroma(hue, 12),
  });
}

/** The CSS custom properties for both light and dark. `data-theme` on <html> forces one; without it the system decides. */
export function themeCss({ seed, style, neutral }: Pick<Theme, "seed" | "style" | "neutral">): string {
  const light = declarations(schemeFor(seed, style, false, neutral), false);
  const dark = declarations(schemeFor(seed, style, true, neutral), true);
  return `:root{color-scheme:light dark;${light}}@media (prefers-color-scheme:dark){:root:not([data-theme=light]){${dark}}}:root[data-theme=dark]{color-scheme:dark;${dark}}:root[data-theme=light]{color-scheme:light}`;
}

const previews = new Map<string, string[]>();

/**
 * Four colors for a swatch tile. Normally primary, secondary and tertiary on the primary container. A tile with its own
 * surface hue (`neutral: "source"`, the Default) shows what the panel really draws instead: the page background with the
 * primary, secondary and tertiary containers on it, which are the colors of the cards.
 */
export function previewColors({ seed, style, neutral }: Pick<Theme, "seed" | "style" | "neutral">, dark: boolean): string[] {
  const key = `${seed}|${style}|${neutral ?? ""}|${dark}`;
  let colors = previews.get(key);
  if (!colors) {
    const scheme = schemeFor(seed, style, dark, neutral);
    const roles = neutral === "source" ? [M.primaryContainer, M.secondaryContainer, M.tertiaryContainer, M.surface] : [M.primary, M.secondary, M.tertiary, M.primaryContainer];
    colors = roles.map((role) => hexFromArgb(role.getArgb(scheme)));
    previews.set(key, colors);
  }
  return colors;
}
