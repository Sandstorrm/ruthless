// Puts the Guard APK where the Server serves it from (server/apk/ruthless-guard.apk).
//   node scripts/fetch-guard-apk.mjs         (run from server/, as the Docker build does)
// The APK is not in git. server/apk/guard.json pins the one this commit ships: its build code, the SHA-256 and the URL
// of the GitHub Release asset it is published as (scripts/publish-apk.sh writes the file). The download is checked
// against the hash, so a build is the same bytes whoever runs it, and a changed or broken download stops the build.
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const sha256 = (bytes) => createHash("sha256").update(bytes).digest("hex");

/** Reads and checks the pin file. */
export function readPin(path) {
  const pin = JSON.parse(readFileSync(path, "utf8"));
  if (!Number.isInteger(pin.code) || !/^[0-9a-f]{64}$/.test(pin.sha256) || !/^https:\/\//.test(pin.url)) {
    throw new Error(`${path} must hold an integer code, a lowercase SHA-256 and an https url`);
  }
  return pin;
}

/**
 * Makes sure `dest` holds the pinned APK: kept if it is already the pinned bytes, otherwise downloaded and checked.
 * Returns "kept" or "downloaded". Throws when the download fails or is not the pinned file.
 */
export async function ensureApk({ pinPath, dest, fetchFn = fetch }) {
  const pin = readPin(pinPath);
  if (existsSync(dest) && sha256(readFileSync(dest)) === pin.sha256) return "kept";
  const res = await fetchFn(pin.url);
  if (!res.ok) throw new Error(`Downloading ${pin.url} failed: ${res.status} ${res.statusText}`);
  const bytes = Buffer.from(await res.arrayBuffer());
  const got = sha256(bytes);
  if (got !== pin.sha256) throw new Error(`The APK at ${pin.url} is ${got}, but ${pinPath} pins ${pin.sha256}`);
  mkdirSync(dirname(dest), { recursive: true });
  writeFileSync(dest, bytes);
  return "downloaded";
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const apk = join(dirname(fileURLToPath(import.meta.url)), "..", "apk");
  ensureApk({ pinPath: join(apk, "guard.json"), dest: join(apk, "ruthless-guard.apk") }).then(
    (how) => console.log(`Guard APK ${how}.`),
    (e) => { console.error(e.message); process.exit(1); },
  );
}
