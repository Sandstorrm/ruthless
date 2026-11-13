// The Guard APK the Server hosts, as far as updates care: its version, size and SHA-256.
import { apkVersionCode } from "./apk-version";
import { apkInfo, apkPath } from "./dock-files";

export interface GuardBuild {
  version: number;
  sha256: string;
  size: number;
}

let cached: GuardBuild | null = null;

/** The hosted APK's version, size and SHA-256, or null when there is no APK or it cannot be read. Cheap: the file is read again only when it changes. */
export async function latestGuard(): Promise<GuardBuild | null> {
  try {
    const info = await apkInfo();
    if (!info) return (cached = null);
    if (cached && cached.sha256 === info.sha256) return cached;
    return (cached = { version: await apkVersionCode(apkPath()), sha256: info.sha256, size: info.size });
  } catch (e) {
    console.error("[ruthless] Could not read the Guard APK", e);
    return (cached = null);
  }
}

/** The build the last [latestGuard] call found, for pages that cannot wait. Null before the first call. */
export const cachedGuard = () => cached;

/** For tests. */
export const setCachedGuard = (b: GuardBuild | null) => { cached = b; };

/** A device is out of date when it reports a version older than the hosted APK. One that has not reported is not flagged. */
export const isOutdated = (reported: number | null, latest: GuardBuild | null) => latest !== null && reported !== null && reported < latest.version;
