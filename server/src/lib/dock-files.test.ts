import { spawnSync } from "node:child_process";
import { mkdtempSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { dockBundleInfo, dockCommand, dockScript, fileInfo, sha256Hex, shellQuote } from "./dock-files";

const dirs: string[] = [];
afterEach(() => {
  delete process.env.RUTHLESS_DOCK_PATH;
  for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true });
});
const tmp = () => {
  const d = mkdtempSync(join(tmpdir(), "dock-files-"));
  dirs.push(d);
  return d;
};

describe("dock scripts", () => {
  const sha = "f".repeat(64);
  for (const mode of ["run", "install"] as const) {
    it(`${mode}.sh is valid sh and carries the Server URL and checksum`, () => {
      const script = dockScript(mode, "http://192.168.1.5:3010", sha);
      const dir = tmp();
      const file = join(dir, `${mode}.sh`);
      writeFileSync(file, script);
      expect(spawnSync("sh", ["-n", file]).status).toBe(0);
      expect(script).toContain(`SERVER='http://192.168.1.5:3010'`);
      expect(script).toContain(`BUNDLE_SHA256='${sha}'`);
    });
  }

  it("is the same bytes every time, so its checksum can sit in the command", () => {
    expect(dockScript("run", "http://s", sha)).toBe(dockScript("run", "http://s", sha));
    expect(dockScript("run", "http://s", sha)).not.toBe(dockScript("install", "http://s", sha));
  });

  it("run uses a folder beside you; install needs systemd", () => {
    expect(dockScript("run", "http://s", sha)).toContain('DIR="$PWD/ruthless-dock"');
    expect(dockScript("run", "http://s", sha)).not.toContain("systemctl");
    expect(dockScript("install", "http://s", sha)).toContain('--data "$DIR" --install');
    expect(dockScript("install", "http://s", sha)).not.toContain("systemctl enable"); // The Dock writes its own unit.
  });

  it("refuses a download that does not match the checksum, without running it", () => {
    const dir = tmp();
    // A fake Server: curl is replaced by a function through PATH, serving a bundle whose hash differs.
    const bin = join(dir, "bin");
    spawnSync("mkdir", [bin]);
    writeFileSync(join(bin, "curl"), '#!/bin/sh\nwhile [ $# -gt 0 ]; do if [ "$1" = "-o" ]; then out="$2"; fi; shift; done\necho "console.log(1)" > "$out"\n', { mode: 0o755 });
    const script = join(dir, "run.sh");
    writeFileSync(script, dockScript("run", "http://s", sha));
    const r = spawnSync("sh", [script, "CODE"], { cwd: dir, env: { ...process.env, PATH: `${bin}:${process.env.PATH}` }, encoding: "utf8" });
    expect(r.status).toBe(1);
    expect(r.stderr).toContain("does not match the checksum");
  });

  it("the panel command checks the script before running it", () => {
    const cmd = dockCommand("run", "http://s:3010", "a".repeat(64), "ABCD-EFGH-JKMN");
    expect(cmd).toContain("curl -fsSL 'http://s:3010/v1/dock/run.sh'");
    expect(cmd).toContain(`${"a".repeat(64)}  $f`);
    expect(cmd.indexOf("sha256sum -c")).toBeLessThan(cmd.indexOf('sh "$f"'));
    expect(cmd.endsWith("'ABCD-EFGH-JKMN'")).toBe(true);
  });

  it("quotes for sh", () => {
    expect(shellQuote("it's")).toBe(`'it'\\''s'`);
  });
});

describe("file info", () => {
  it("hashes a file and hashes it again after it changes", async () => {
    const dir = tmp();
    const file = join(dir, "dock.mjs");
    writeFileSync(file, "one");
    expect((await fileInfo(file))?.sha256).toBe(sha256Hex("one"));
    writeFileSync(file, "three");
    expect((await fileInfo(file))?.sha256).toBe(sha256Hex("three"));
    expect(await fileInfo(join(dir, "missing"))).toBeNull();
  });

  it("finds the bundle at RUTHLESS_DOCK_PATH", async () => {
    const dir = tmp();
    const file = join(dir, "d.mjs");
    writeFileSync(file, "x");
    process.env.RUTHLESS_DOCK_PATH = file;
    expect((await dockBundleInfo())?.path).toBe(file);
    process.env.RUTHLESS_DOCK_PATH = join(dir, "none.mjs");
    expect(await dockBundleInfo()).toBeNull();
  });
});
