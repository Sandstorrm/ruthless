import { createHash } from "node:crypto";
import { existsSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { runVersion, runsAsService, updateDock } from "./update";

const dirs: string[] = [];
afterEach(() => { for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true }); });
const tmp = () => { const d = mkdtempSync(join(tmpdir(), "dock-update-")); dirs.push(d); return d; };

const NEW = "export const marker = 'new';\nconsole.log(66);\n";
const sha = (s: string) => createHash("sha256").update(s).digest("hex");

function setup() {
  const dir = tmp();
  const bundle = join(dir, "dock.mjs");
  writeFileSync(bundle, "// old");
  const asked: string[] = [];
  const fetchFn = (async (url: string) => { asked.push(url); return new Response(NEW); }) as unknown as typeof fetch;
  return { dir, bundle, asked, fetchFn };
}
const base = { serverUrl: "http://server:3010", current: 65, service: true, params: { version: 66, sha256: sha(NEW) } };

describe("updateDock", () => {
  it("fetches from its own Server, checks the file, keeps the old one as .bak and swaps the new one in", async () => {
    const s = setup();
    const detail = await updateDock({ ...base, bundle: s.bundle, fetchFn: s.fetchFn, check: async () => "66" });
    expect(detail).toMatch(/65 to 66/);
    expect(s.asked).toEqual(["http://server:3010/v1/dock/dock.mjs"]);
    expect(readFileSync(s.bundle, "utf8")).toBe(NEW);
    expect(readFileSync(`${s.bundle}.bak`, "utf8")).toBe("// old");
    expect(readdirSync(s.dir).sort()).toEqual(["dock.mjs", "dock.mjs.bak"]); // The staged file is gone.
  });

  it("changes nothing when the checksum is wrong", async () => {
    const s = setup();
    await expect(updateDock({ ...base, params: { version: 66, sha256: "0".repeat(64) }, bundle: s.bundle, fetchFn: s.fetchFn, check: async () => "66" })).rejects.toThrow(/checksum/);
    expect(readFileSync(s.bundle, "utf8")).toBe("// old");
    expect(readdirSync(s.dir)).toEqual(["dock.mjs"]);
  });

  it("changes nothing when the new file reports another version, or does not start", async () => {
    const s = setup();
    await expect(updateDock({ ...base, bundle: s.bundle, fetchFn: s.fetchFn, check: async () => "70" })).rejects.toThrow(/version 70, not 66/);
    await expect(updateDock({ ...base, bundle: s.bundle, fetchFn: s.fetchFn, check: async () => { throw new Error("The new Dock does not start: boom"); } })).rejects.toThrow(/does not start/);
    expect(readFileSync(s.bundle, "utf8")).toBe("// old");
    expect(readdirSync(s.dir)).toEqual(["dock.mjs"]);
  });

  it("changes nothing when the Server does not answer", async () => {
    const s = setup();
    const fetchFn = (async () => new Response("no", { status: 404 })) as unknown as typeof fetch;
    await expect(updateDock({ ...base, bundle: s.bundle, fetchFn, check: async () => "66" })).rejects.toThrow(/404/);
    expect(readFileSync(s.bundle, "utf8")).toBe("// old");
  });

  it("does not update a Dock that cannot restart itself", async () => {
    const s = setup();
    await expect(updateDock({ ...base, service: false, bundle: s.bundle, fetchFn: s.fetchFn, check: async () => "66" })).rejects.toThrow(/not as a service/);
    expect(s.asked).toEqual([]);
  });

  it("does nothing when it is already on that version or newer", async () => {
    const s = setup();
    expect(await updateDock({ ...base, current: 66, bundle: s.bundle, fetchFn: s.fetchFn })).toMatch(/Already/);
    expect(await updateDock({ ...base, current: 70, bundle: s.bundle, fetchFn: s.fetchFn })).toMatch(/Already/);
    expect(s.asked).toEqual([]);
  });
});

describe("runVersion", () => {
  it("runs a bundle with --version and reads what it prints", async () => {
    const dir = tmp();
    const file = join(dir, "x.mjs");
    writeFileSync(file, "console.log(66);");
    expect(await runVersion(file)).toBe("66");
    writeFileSync(file, "this is not javascript (");
    await expect(runVersion(file)).rejects.toThrow(/does not start/);
    expect(existsSync(file)).toBe(true);
  });
});

describe("runsAsService", () => {
  it("is true when the unit says so", () => {
    expect(runsAsService({ RUTHLESS_DOCK_SERVICE: "1" }, 4242)).toBe(true);
  });
  it("is true for an older unit: systemd is the parent and gave it a journal", () => {
    expect(runsAsService({ INVOCATION_ID: "abc", JOURNAL_STREAM: "8:1" }, 1)).toBe(true);
  });
  it("is false for a background run inside a systemd session, or a terminal", () => {
    expect(runsAsService({ INVOCATION_ID: "abc", JOURNAL_STREAM: "8:1" }, 4242)).toBe(false);
    expect(runsAsService({ INVOCATION_ID: "abc" }, 1)).toBe(false);
    expect(runsAsService({}, 1)).toBe(false);
  });
});
