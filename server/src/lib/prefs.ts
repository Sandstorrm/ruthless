// Panel display preferences, kept in a cookie per browser (like the theme).
export const PREFS_COOKIE = "ruthless-prefs";

export interface Prefs {
  /** Show package names (com.example.app) next to app names. Off by default. */
  showPackages: boolean;
  /** Show a Dock's name where the panel mentions one (the Home card, "Seen by ..."). On by default. */
  showDockNames: boolean;
}

export const DEFAULT_PREFS: Prefs = { showPackages: false, showDockNames: true };

export function parsePrefs(raw: string | undefined): Prefs {
  try {
    const v = JSON.parse(raw ?? "") as Partial<Prefs>;
    return { showPackages: v.showPackages === true, showDockNames: v.showDockNames !== false };
  } catch {
    return DEFAULT_PREFS;
  }
}

/** Changes some preferences from the browser, keeping the others as they are. */
export function savePrefs(patch: Partial<Prefs>): Prefs {
  const raw = document.cookie.split("; ").find((c) => c.startsWith(`${PREFS_COOKIE}=`))?.slice(PREFS_COOKIE.length + 1);
  const next = { ...parsePrefs(raw && decodeURIComponent(raw)), ...patch };
  document.cookie = `${PREFS_COOKIE}=${encodeURIComponent(JSON.stringify(next))}; path=/; max-age=31536000; samesite=lax`;
  return next;
}
