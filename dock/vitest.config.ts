import { readFileSync } from "node:fs";
import { defineConfig } from "vitest/config";

const releases = readFileSync(new URL("../schema/RELEASES", import.meta.url), "utf8")
  .split("\n").map((l) => l.trim()).filter((l) => l && !l.startsWith("#")).map((l) => l.split(/\s+/).join(":")).join(",");

export default defineConfig({
  define: {
    __DOCK_VERSION__: String(Number(readFileSync(new URL("../schema/VERSION", import.meta.url), "utf8").trim())),
    __DOCK_RELEASES__: JSON.stringify(releases),
  },
  test: { include: ["src/**/*.test.ts", "drivers/**/*.test.ts"] },
});
