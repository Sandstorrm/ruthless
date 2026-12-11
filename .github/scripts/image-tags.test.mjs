// node --test .github/scripts/image-tags.test.mjs
import test from "node:test";
import assert from "node:assert/strict";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";
import { dirname, join } from "node:path";
import { parseReleaseLines, tagsFor, versionName } from "./image-tags.mjs";

const here = dirname(fileURLToPath(import.meta.url));
const vectors = JSON.parse(readFileSync(join(here, "..", "..", "schema", "testvectors", "version-name.json"), "utf8"));

// The vectors give releases as "1:78,2:x"; turn the ones that read into the lines of schema/RELEASES.
const asLines = (compact) => compact.split(",").map((p) => p.trim().replace(":", " ")).join("\n");

test("names agree with the shared vectors", () => {
  for (const c of vectors.cases) {
    assert.equal(versionName(c.code, parseReleaseLines(asLines(c.releases))), c.name, JSON.stringify(c));
  }
});

test("a release gets :latest, a later build does not", () => {
  const rel = parseReleaseLines("# comment\n1 78\n");
  assert.deepEqual(tagsFor(78, rel), { name: "1", tags: ["edge", "1", "latest"] });
  assert.deepEqual(tagsFor(79, rel), { name: "1-79", tags: ["edge", "1-79"] });
  assert.deepEqual(tagsFor(77, rel), { name: "0-77", tags: ["edge", "0-77"] });
});
