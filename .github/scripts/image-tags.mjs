// Works out the tags of the Server image from schema/VERSION and schema/RELEASES (plan step 25, spec: Versioning).
//   node .github/scripts/image-tags.mjs [image]      prints one "image:tag" per line
// Every build gets :edge and :<name> (the build's name, for example 1-79); a build cut as a release (its name is a
// whole number) also gets :latest. The name rules are the ones in server/src/lib/version-name.ts, checked against the same
// test vectors by image-tags.test.mjs.
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";

/** "1 78" lines of schema/RELEASES as [{release, code}]. Comments and lines that do not read are skipped. */
export function parseReleaseLines(text) {
  return text.split("\n").flatMap((line) => {
    const m = /^\s*(\d+)\s+(\d+)\s*$/.exec(line);
    return m ? [{ release: Number(m[1]), code: Number(m[2]) }] : [];
  });
}

export function versionName(code, releases) {
  let latest;
  for (const r of releases) if (r.code <= code && (!latest || r.code > latest.code)) latest = r;
  if (!latest) return `0-${code}`;
  return latest.code === code ? String(latest.release) : `${latest.release}-${code}`;
}

export function tagsFor(code, releases) {
  const name = versionName(code, releases);
  const tags = ["edge", name];
  if (/^\d+$/.test(name)) tags.push("latest");
  return { name, tags };
}

if (process.argv[1] === fileURLToPath(import.meta.url)) {
  const schema = join(dirname(fileURLToPath(import.meta.url)), "..", "..", "schema");
  const code = Number(readFileSync(join(schema, "VERSION"), "utf8").trim());
  if (!Number.isInteger(code) || code < 1) throw new Error("schema/VERSION is not a build code");
  const releases = parseReleaseLines(readFileSync(join(schema, "RELEASES"), "utf8"));
  const image = process.argv[2] ?? "ghcr.io/sandstorrm/ruthless";
  const { tags } = tagsFor(code, releases);
  for (const t of tags) console.log(`${image}:${t}`);
}
