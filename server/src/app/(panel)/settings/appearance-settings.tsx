"use client";
import { useEffect, useState } from "react";
import { Segmented } from "@/app/controls";
import { Icon } from "@/app/icons";
import { PRESET_SEEDS, previewColors, STYLES, THEME_COOKIE, themeCss, type Mode, type StyleName, type Theme } from "@/lib/theme";

/** Applies a theme at once and remembers it in a cookie, which the server reads for the next page load. */
function apply(theme: Theme) {
  const root = document.documentElement;
  if (theme.mode === "system") root.removeAttribute("data-theme");
  else root.dataset.theme = theme.mode;
  const style = document.getElementById("theme-vars");
  if (style) style.textContent = themeCss(theme);
  document.cookie = `${THEME_COOKIE}=${encodeURIComponent(JSON.stringify(theme))}; path=/; max-age=31536000; samesite=lax`;
}

/** Whether the page is showing its dark colors, so the previews match. */
function useDark(mode: Mode): boolean {
  const [system, setSystem] = useState(false);
  useEffect(() => {
    const query = window.matchMedia("(prefers-color-scheme: dark)");
    const update = () => setSystem(query.matches);
    update();
    query.addEventListener("change", update);
    return () => query.removeEventListener("change", update);
  }, []);
  return mode === "dark" || (mode === "system" && system);
}

/** A tile showing the palette a seed would make: primary, secondary and tertiary on the primary container. */
function PreviewTile({ seed, style, neutral, dark, selected }: { seed: string; style: StyleName; neutral?: "source"; dark: boolean; selected: boolean }) {
  const [primary, secondary, tertiary, container] = previewColors({ seed, style, neutral }, dark);
  return (
    <span className="tile" data-selected={selected} style={{ "--p": primary, "--s": secondary, "--t": tertiary, "--c": container } as React.CSSProperties}>
      <i /><i /><i />
      <Icon name="check" />
    </span>
  );
}

export function AppearanceSettings({ initial }: { initial: Theme }) {
  const [theme, setTheme] = useState(initial);
  const change = (patch: Partial<Theme>) => {
    const next = { ...theme, ...patch };
    setTheme(next);
    apply(next);
  };
  const isPreset = PRESET_SEEDS.some((p) => p.seed === theme.seed && p.neutral === theme.neutral);
  const dark = useDark(theme.mode);

  return (
    <div className="card">
      <div className="setting">
        <div><strong>Theme</strong><small>Follow your device, or stay light or dark.</small></div>
        <Segmented name="mode" label="Theme" value={theme.mode} onChange={(mode: Mode) => change({ mode })} options={[
          { value: "system", label: "System" },
          { value: "light", label: "Light" },
          { value: "dark", label: "Dark" },
        ]} />
      </div>
      <div className="setting">
        <div><strong>Palette style</strong><small>How boldly the seed color spreads across the panel.</small></div>
        <Segmented name="style" label="Palette style" value={theme.style} onChange={(style: StyleName) => change({ style })} options={
          (Object.keys(STYLES) as StyleName[]).map((value) => ({ value, label: STYLES[value].label }))
        } />
      </div>
      <div>
        <strong>Color</strong>
        <div className="swatches" role="radiogroup" aria-label="Seed color">
          {PRESET_SEEDS.map((p) => {
            const selected = theme.seed === p.seed && theme.neutral === p.neutral;
            return (
            <label key={p.name} className="swatch">
              <input type="radio" name="seed" value={p.name} checked={selected} onChange={() => change({ seed: p.seed, neutral: p.neutral })} />
              <PreviewTile seed={p.seed} style={theme.style} neutral={p.neutral} dark={dark} selected={selected} />
              <small>{p.name}</small>
            </label>
            );
          })}
          <label className="swatch custom" data-selected={!isPreset}>
            <input type="color" value={theme.seed} onChange={(e) => change({ seed: e.target.value, neutral: undefined })} aria-label="Custom color" />
            {isPreset ? <span className="tile rainbow"><Icon name="plus" /></span> : <PreviewTile seed={theme.seed} style={theme.style} dark={dark} selected />}
            <small>Custom</small>
          </label>
        </div>
      </div>
      <small className="muted">Saved in this browser only.</small>
    </div>
  );
}
