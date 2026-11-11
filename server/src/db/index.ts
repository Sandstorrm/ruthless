import Database from "better-sqlite3";
import { drizzle, type BetterSQLite3Database } from "drizzle-orm/better-sqlite3";
import { migrate } from "drizzle-orm/better-sqlite3/migrator";
import { mkdirSync } from "node:fs";
import { dirname, join } from "node:path";
import * as schema from "./schema";

export type Db = BetterSQLite3Database<typeof schema>;

/** The underlying connection. Only tests use it, for raw queries. */
export const sqliteOf = (db: Db) => (db as unknown as { $client: Database.Database }).$client;

/** Opens (and migrates) a database. `path` may be ":memory:" for tests. */
export function openDb(path: string): Db {
  if (path !== ":memory:") mkdirSync(dirname(path), { recursive: true });
  const sqlite = new Database(path);
  sqlite.pragma("journal_mode = WAL");
  sqlite.pragma("foreign_keys = ON");
  const db = drizzle(sqlite, { schema });
  migrate(db, { migrationsFolder: process.env.RUTHLESS_MIGRATIONS_DIR ?? join(process.cwd(), "drizzle") });
  return db;
}

// Next may load this module more than once (instrumentation and route bundles), so share one handle.
const g = globalThis as unknown as { __ruthlessDb?: Db };

export function getDb(): Db {
  g.__ruthlessDb ??= openDb(process.env.RUTHLESS_DB_PATH ?? join(process.cwd(), "data", "ruthless.db"));
  return g.__ruthlessDb;
}
