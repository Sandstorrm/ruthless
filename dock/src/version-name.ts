// The name of a build (spec: Versioning); the same rules as server/src/lib/version-name.ts and core/VersionName.kt, checked
// against schema/testvectors/version-name.json. The code is what the Dock compares; the name is what it shows.

export interface Release { release: number; code: number }

/** The compact form, "1:78,2:85". Entries that do not read are skipped. */
export function parseReleases(text: string): Release[] {
  return text.split(",").flatMap((part) => {
    const m = /^\s*(\d+)\s*:\s*(\d+)\s*$/.exec(part);
    return m ? [{ release: Number(m[1]), code: Number(m[2]) }] : [];
  });
}

export function versionName(code: number, releases: Release[]): string {
  let latest: Release | undefined;
  for (const r of releases) if (r.code <= code && (!latest || r.code > latest.code)) latest = r;
  if (!latest) return `0-${code}`;
  return latest.code === code ? String(latest.release) : `${latest.release}-${code}`;
}
