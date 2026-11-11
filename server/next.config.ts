import { readFileSync } from "node:fs";
import { join } from "node:path";
import type { NextConfig } from "next";

// The repo-wide version lives in schema/VERSION (see schema/README.md).
const version = readFileSync(join(process.cwd(), "..", "schema", "VERSION"), "utf8").trim();

const config: NextConfig = {
  output: "standalone",
  agentRules: false,
  serverExternalPackages: ["better-sqlite3", "ws"],
  env: { RUTHLESS_VERSION: version },
};

export default config;
