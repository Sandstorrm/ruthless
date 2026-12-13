// Bundles the Dock into one JavaScript file, dist/dock.mjs, and each driver (drivers/) into its own, dist/drivers/.
// The Server's Docker build runs this and hosts the results.
// The repo version (schema/VERSION) is written into the bundle, so a Dock reports the version it was built from.
import { build } from "esbuild";
import { createHash } from "node:crypto";
import { mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { fileURLToPath } from "node:url";

const here = fileURLToPath(new URL(".", import.meta.url));
const version = Number(readFileSync(new URL("../schema/VERSION", import.meta.url), "utf8").trim());
if (!Number.isInteger(version)) throw new Error("schema/VERSION is not a whole number");
// The releases (schema/RELEASES) as "1:78,2:85", so the Dock can show its build's name.
const releases = readFileSync(new URL("../schema/RELEASES", import.meta.url), "utf8")
  .split("\n").map((l) => l.trim()).filter((l) => l && !l.startsWith("#")).map((l) => l.split(/\s+/).join(":")).join(",");

await build({
  entryPoints: [`${here}src/main.ts`],
  outfile: `${here}dist/dock.mjs`,
  bundle: true,
  platform: "node",
  target: "node22",
  format: "esm",
  define: { __DOCK_VERSION__: String(version), __DOCK_RELEASES__: JSON.stringify(releases) },
  // `ws` reaches for these native add-ons only when they are installed, and works without them.
  external: ["bufferutil", "utf-8-validate"],
  // ESM has no `require`, which some bundled CommonJS code (ws) expects.
  banner: { js: "#!/usr/bin/env node\nimport { createRequire as __createRequire } from 'node:module';\nconst require = __createRequire(import.meta.url);" },
  legalComments: "none",
});
console.log(`Built dist/dock.mjs for version ${version}.`);

// The drivers are no part of the program above: each is built by itself and listed with what a Dock needs to know before
// it has it (drivers/types.ts).
const out = `${here}dist/drivers`;
rmSync(out, { recursive: true, force: true });
mkdirSync(out, { recursive: true });
const drivers = [];
for (const d of readdirSync(`${here}drivers`, { withFileTypes: true })) {
  if (!d.isDirectory()) continue;
  const manifest = JSON.parse(readFileSync(`${here}drivers/${d.name}/driver.json`, "utf8"));
  if (manifest.id !== d.name) throw new Error(`drivers/${d.name}/driver.json says it is "${manifest.id}"`);
  const outfile = `${out}/${manifest.id}.mjs`;
  await build({ entryPoints: [`${here}drivers/${d.name}/index.ts`], outfile, bundle: true, platform: "node", target: "node22", format: "esm", legalComments: "none" });
  drivers.push({ ...manifest, sha256: createHash("sha256").update(readFileSync(outfile)).digest("hex") });
}
writeFileSync(`${out}/index.json`, `${JSON.stringify({ drivers }, null, 2)}\n`);
console.log(`Built ${drivers.length} driver${drivers.length === 1 ? "" : "s"}: ${drivers.map((d) => d.id).join(", ")}.`);
