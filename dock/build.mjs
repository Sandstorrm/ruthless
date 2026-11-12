// Bundles the Dock into one JavaScript file, dist/dock.mjs. The Server's Docker build runs this and hosts the result.
// The repo version (schema/VERSION) is written into the bundle, so a Dock reports the version it was built from.
import { build } from "esbuild";
import { readFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const here = fileURLToPath(new URL(".", import.meta.url));
const version = Number(readFileSync(new URL("../schema/VERSION", import.meta.url), "utf8").trim());
if (!Number.isInteger(version)) throw new Error("schema/VERSION is not a whole number");

await build({
  entryPoints: [`${here}src/main.ts`],
  outfile: `${here}dist/dock.mjs`,
  bundle: true,
  platform: "node",
  target: "node22",
  format: "esm",
  define: { __DOCK_VERSION__: String(version) },
  // `ws` reaches for these native add-ons only when they are installed, and works without them.
  external: ["bufferutil", "utf-8-validate"],
  // ESM has no `require`, which some bundled CommonJS code (ws) expects.
  banner: { js: "#!/usr/bin/env node\nimport { createRequire as __createRequire } from 'node:module';\nconst require = __createRequire(import.meta.url);" },
  legalComments: "none",
});
console.log(`Built dist/dock.mjs for version ${version}.`);
