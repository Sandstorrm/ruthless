import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { parseReleases, versionName } from "./version-name";

const vectors = JSON.parse(readFileSync(new URL("../../../schema/testvectors/version-name.json", import.meta.url), "utf8")) as {
  cases: { releases: string; code: number; name: string }[];
};

describe("build names (schema/testvectors/version-name.json)", () => {
  for (const c of vectors.cases) {
    it(`${c.releases || "no releases"}, code ${c.code} is ${c.name}`, () => {
      expect(versionName(c.code, parseReleases(c.releases))).toBe(c.name);
    });
  }
});
