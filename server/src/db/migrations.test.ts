import Database from "better-sqlite3";
import { drizzle } from "drizzle-orm/better-sqlite3";
import { migrate } from "drizzle-orm/better-sqlite3/migrator";
import { cpSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";

const dirs: string[] = [];
afterEach(() => {
  for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true });
});

describe("migration 0010 (docks)", () => {
  it("keeps the commands a server already holds when commands.device_id becomes optional", () => {
    const real = join(process.cwd(), "drizzle");
    // The migrations as they stood before 0010: the same files with the journal cut short.
    const before = mkdtempSync(join(tmpdir(), "migrations-"));
    dirs.push(before);
    cpSync(real, before, { recursive: true });
    const journal = JSON.parse(readFileSync(join(real, "meta", "_journal.json"), "utf8")) as { entries: { tag: string }[] };
    journal.entries = journal.entries.filter((e) => e.tag < "0010");
    writeFileSync(join(before, "meta", "_journal.json"), JSON.stringify(journal));

    const sqlite = new Database(":memory:");
    sqlite.pragma("foreign_keys = ON");
    const db = drizzle(sqlite);
    migrate(db, { migrationsFolder: before });
    sqlite.exec(`
      insert into users (id, name, created_at, bundle_version) values ('u', 'Ada', 1, 1);
      insert into devices (id, user_id, name, paired_at) values ('d', 'u', 'Tab', 1);
      insert into commands (id, device_id, type, params, issued_at, status, detail) values ('c1', 'd', 'sync_policy', '{"a":1}', 5, 'done', 'ok');
    `);

    migrate(db, { migrationsFolder: real });
    expect(sqlite.prepare("select id, device_id, dock_id, type, params, issued_at, status, detail from commands").all()).toEqual([
      { id: "c1", device_id: "d", dock_id: null, type: "sync_policy", params: '{"a":1}', issued_at: 5, status: "done", detail: "ok" },
    ]);
    // A Dock's command has no device, and the index and cascade still work.
    sqlite.exec(`insert into docks (id, name, paired_at) values ('k', 'Dock', 1); insert into commands (id, dock_id, type, issued_at) values ('c2', 'k', 'setup_tablet', 6);`);
    sqlite.exec("delete from docks where id = 'k'");
    expect(sqlite.prepare("select count(*) n from commands").get()).toEqual({ n: 1 });
    sqlite.exec("delete from devices where id = 'd'");
    expect(sqlite.prepare("select count(*) n from commands").get()).toEqual({ n: 0 });
  });
});
