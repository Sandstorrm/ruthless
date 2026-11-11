// Panel display preferences, kept in a cookie per browser (like the theme).
export const PREFS_COOKIE = "ruthless-prefs";

export interface Prefs {
  /** Show package names (com.example.app) next to app names. Off by default. */
  showPackages: boolean;
}

export const DEFAULT_PREFS: Prefs = { showPackages: false };

export function parsePrefs(raw: string | undefined): Prefs {
  try {
    const v = JSON.parse(raw ?? "") as Partial<Prefs>;
    return { showPackages: v.showPackages === true };
  } catch {
    return DEFAULT_PREFS;
  }
}
