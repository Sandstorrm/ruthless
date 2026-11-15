import { readFileSync } from "node:fs";
import { describe, expect, it } from "vitest";
import { describeEvent, EVENT_TYPES } from "./log-format";

// The Admin app's Kotlin port (android/admin/.../logs/LogFormat.kt) checks the same file. Change a sentence here, regenerate the file's `expected`, and fix the port.
const vectors = JSON.parse(readFileSync(new URL("../../../schema/testvectors/log-format.json", import.meta.url), "utf8")) as {
  cases: { type: string; data: Record<string, unknown>; expected: { label: string; summary: string; tone: string } }[];
};
const app = (pkg: string) => (pkg === "com.duolingo" ? "Duolingo" : pkg);

describe("shared test vectors (schema/testvectors/log-format.json)", () => {
  it("covers every event type the Logs filter lists", () => {
    const covered = new Set(vectors.cases.map((c) => c.type));
    expect(EVENT_TYPES.filter((t) => !covered.has(t))).toEqual([]);
  });

  it("describes each case the way the file says", () => {
    for (const c of vectors.cases) expect(describeEvent(c.type, c.data, app), `${c.type} ${JSON.stringify(c.data)}`).toEqual(c.expected);
  });
});
