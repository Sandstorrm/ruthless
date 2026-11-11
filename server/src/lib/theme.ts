// The panel's color theme, shared by the server (first paint, from a cookie) and the Settings page (live preview).
// Colors are the Material 3 roles generated from one seed color with material-color-utilities.
import { argbFromHex, hexFromArgb, Hct, MaterialDynamicColors as M, SchemeExpressive, SchemeFruitSalad, SchemeTonalSpot, SchemeVibrant, TonalPalette, type DynamicScheme } from "@material/material-color-utilities";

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
}

export const DEFAULT_THEME: Theme = { mode: "system", seed: "#6750a4", style: "expressive" };

export const PRESET_SEEDS = [
  { name: "Violet", seed: "#6750a4" },
  { name: "Blue", seed: "#2f6bd9" },
  { name: "Teal", seed: "#00897b" },
  { name: "Green", seed: "#4c9a2a" },
  { name: "Amber", seed: "#e69100" },
  { name: "Orange", seed: "#e8590c" },
  { name: "Pink", seed: "#d81b72" },
  { name: "Red", seed: "#d32f2f" },
] as const;

/** Reads a stored theme and falls back to the default for anything that is not valid. */
export function parseTheme(raw: string | undefined): Theme {
  try {
    const v = JSON.parse(raw ?? "") as Partial<Theme>;
    return {
      mode: MODES.includes(v.mode as Mode) ? (v.mode as Mode) : DEFAULT_THEME.mode,
      seed: typeof v.seed === "string" && /^#[0-9a-f]{6}$/i.test(v.seed) ? v.seed.toLowerCase() : DEFAULT_THEME.seed,
      style: v.style && v.style in STYLES ? v.style : DEFAULT_THEME.style,
    };
  } catch {
    return DEFAULT_THEME;
  }
}

const ROLES = {
  primary: M.primary, onPrimary: M.onPrimary, primaryContainer: M.primaryContainer, onPrimaryContainer: M.onPrimaryContainer,
  secondary: M.secondary, onSecondary: M.onSecondary, secondaryContainer: M.secondaryContainer, onSecondaryContainer: M.onSecondaryContainer,
  tertiary: M.tertiary, onTertiary: M.onTertiary, tertiaryContainer: M.tertiaryContainer, onTertiaryContainer: M.onTertiaryContainer,
  error: M.error, onError: M.onError, errorContainer: M.errorContainer, onErrorContainer: M.onErrorContainer,
  surface: M.surface, onSurface: M.onSurface, surfaceVariant: M.surfaceVariant, onSurfaceVariant: M.onSurfaceVariant,
  outline: M.outline, outlineVariant: M.outlineVariant,
  inverseSurface: M.inverseSurface, inverseOnSurface: M.inverseOnSurface, inversePrimary: M.inversePrimary,
  surfaceDim: M.surfaceDim, surfaceBright: M.surfaceBright,
  surfaceContainerLowest: M.surfaceContainerLowest, surfaceContainerLow: M.surfaceContainerLow, surfaceContainer: M.surfaceContainer,
  surfaceContainerHigh: M.surfaceContainerHigh, surfaceContainerHighest: M.surfaceContainerHighest,
};

const kebab = (s: string) => s.replace(/[A-Z]/g, (c) => "-" + c.toLowerCase());

function declarations(scheme: DynamicScheme, dark: boolean): string {
  const out = Object.entries(ROLES).map(([name, role]) => `--md-${kebab(name)}:${hexFromArgb(role.getArgb(scheme))};`);
  // Success and warning are custom roles built the same way, so they keep working in both modes.
  const custom = (name: string, hue: number, chroma: number) => {
    const p = TonalPalette.fromHueAndChroma(hue, chroma);
    return `--${name}:${hexFromArgb(p.tone(dark ? 80 : 40))};--${name}-container:${hexFromArgb(p.tone(dark ? 30 : 90))};--on-${name}-container:${hexFromArgb(p.tone(dark ? 90 : 10))};`;
  };
  out.push(custom("ok", 145, 40), custom("warn", 70, 60));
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

/** The CSS custom properties for both light and dark. `data-theme` on <html> forces one; without it the system decides. */
export function themeCss({ seed, style }: Pick<Theme, "seed" | "style">): string {
  const Scheme = STYLES[style].scheme;
  const source = sourceFor(seed, style);
  const light = declarations(new Scheme(source, false, 0), false);
  const dark = declarations(new Scheme(source, true, 0), true);
  return `:root{color-scheme:light dark;${light}}@media (prefers-color-scheme:dark){:root:not([data-theme=light]){${dark}}}:root[data-theme=dark]{color-scheme:dark;${dark}}:root[data-theme=light]{color-scheme:light}`;
}

const previews = new Map<string, string[]>();

/** Four colors that show what a seed and style look like: primary, secondary, tertiary and the primary container. */
export function previewColors({ seed, style }: Pick<Theme, "seed" | "style">, dark: boolean): string[] {
  const key = `${seed}|${style}|${dark}`;
  let colors = previews.get(key);
  if (!colors) {
    const scheme = new STYLES[style].scheme(sourceFor(seed, style), dark, 0);
    colors = [M.primary, M.secondary, M.tertiary, M.primaryContainer].map((role) => hexFromArgb(role.getArgb(scheme)));
    previews.set(key, colors);
  }
  return colors;
}
