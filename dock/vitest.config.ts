import { readFileSync } from "node:fs";
import { defineConfig } from "vitest/config";

export default defineConfig({
  define: { __DOCK_VERSION__: String(Number(readFileSync(new URL("../schema/VERSION", import.meta.url), "utf8").trim())) },
  test: { include: ["src/**/*.test.ts"] },
});
