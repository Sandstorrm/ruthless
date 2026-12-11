// The name of a build (spec: Versioning). The build code (schema/VERSION, Android's versionCode) only ever goes up and is what
// every comparison uses; the name is how it is shown: "1" for the build a release was cut at, "1-79" for later builds, "0-77"
// before the first release. Client-safe. The same rules are in dock/src/version-name.ts and core/VersionName.kt, checked
// against schema/testvectors/version-name.json.

export interface Release { release: number; code: number }

/** The compact form, "1:78,2:85" (next.config.ts builds it from schema/RELEASES). Entries that do not read are skipped. */
export function parseReleases(text: string | undefined): Release[] {
  return (text ?? "").split(",").flatMap((part) => {
    const m = /^\s*(\d+)\s*:\s*(\d+)\s*$/.exec(part);
    return m ? [{ release: Number(m[1]), code: Number(m[2]) }] : [];
  });
}

/** The name for a build [code]. [releases] defaults to the ones this build was made with. */
export function versionName(code: number, releases: Release[] = parseReleases(process.env.RUTHLESS_RELEASES)): string {
  let latest: Release | undefined;
  for (const r of releases) if (r.code <= code && (!latest || r.code > latest.code)) latest = r;
  if (!latest) return `0-${code}`;
  return latest.code === code ? String(latest.release) : `${latest.release}-${code}`;
}
