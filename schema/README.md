# schema

`openapi.yaml` is the single source of truth for the policy document, capabilities, commands and log entries. Merge rules are in `MERGE.md`. The repo-wide build code is in `VERSION`; the names it is shown as (`1`, `1-79`) come from `RELEASES`, checked by `testvectors/version-name.json`.

## Regenerating types

Needs Node 22 or newer and a JVM (the Kotlin generator is a jar).

```bash
cd schema
npm install
npm run lint
npm run gen
```

This writes:

- `server/src/generated/schema.d.ts` and `dock/src/generated/schema.d.ts` (TypeScript)
- `android/core/src/main/kotlin/me/sandstorm/ruthless/core/model/` (Kotlin, kotlinx.serialization)

Generated files are committed so Android builds don't need Node. Don't edit them by hand; `gen.mjs` post-processes the Kotlin output to work around generator bugs.
