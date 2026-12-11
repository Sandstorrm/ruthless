import { readFileSync } from "node:fs";
import { join } from "node:path";
import type { NextConfig } from "next";

// The repo-wide version lives in schema/VERSION (see schema/README.md).
const version = readFileSync(join(process.cwd(), "..", "schema", "VERSION"), "utf8").trim();
// The releases (schema/RELEASES) as "1:78,2:85", for the names the panel shows (src/lib/version-name.ts).
const releases = readFileSync(join(process.cwd(), "..", "schema", "RELEASES"), "utf8")
  .split("\n").map((l) => l.trim()).filter((l) => l && !l.startsWith("#")).map((l) => l.split(/\s+/).join(":")).join(",");

const config: NextConfig = {
  output: "standalone",
  agentRules: false,
  serverExternalPackages: ["better-sqlite3", "ws"],
  env: { RUTHLESS_VERSION: version, RUTHLESS_RELEASES: releases },
};

export default config;
