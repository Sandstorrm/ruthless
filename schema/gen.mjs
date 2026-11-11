// Generates TypeScript types for server and dock, and Kotlin models for android/core.
// Run from schema/: npm run gen
import { execFileSync } from "node:child_process";
import { cpSync, mkdirSync, readdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const root = join(here, "..");
const spec = join(here, "openapi.yaml");
const run = (cmd, args) => execFileSync(cmd, args, { cwd: here, stdio: "inherit" });

// TypeScript
for (const target of ["server/src/generated", "dock/src/generated"]) {
  mkdirSync(join(root, target), { recursive: true });
  run("npx", ["openapi-typescript", spec, "-o", join(root, target, "schema.d.ts")]);
}

// Kotlin (models only, kotlinx.serialization)
const kotlinOut = join(root, "android/core/src/main/kotlin");
const tmp = join(here, ".kotlin-gen");
rmSync(tmp, { recursive: true, force: true });
run("npx", [
  "openapi-generator-cli", "generate",
  "-g", "kotlin",
  "-i", spec,
  "-o", tmp,
  "--global-property", "models,modelDocs=false,modelTests=false,supportingFiles=",
  "--additional-properties",
  "serializationLibrary=kotlinx_serialization,library=jvm-retrofit2,useCoroutines=true,packageName=me.sandstorm.ruthless.core,modelPackage=me.sandstorm.ruthless.core.model,enumPropertyNaming=UPPERCASE",
]);
const generated = join(kotlinOut, "me/sandstorm/ruthless/core/model");
rmSync(generated, { recursive: true, force: true });
mkdirSync(generated, { recursive: true });
cpSync(join(tmp, "src/main/kotlin/me/sandstorm/ruthless/core/model"), generated, { recursive: true });
// The generator marks maps and enums @Contextual, which needs a serializers module at runtime. Drop it.
// Free-form objects come out as Map<String, Any>, which kotlinx.serialization can't encode. Use JsonObject.
for (const f of readdirSync(generated)) {
  const file = join(generated, f);
  writeFileSync(file, readFileSync(file, "utf8").replaceAll("@Contextual ", "")
      .replaceAll("kotlin.collections.Map<kotlin.String, kotlin.Any>", "kotlinx.serialization.json.JsonObject"));
}
rmSync(tmp, { recursive: true, force: true });
console.log("Generated.");
