import { spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, symlinkSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { dockCommands } from "./dock-commands";
import { dockBundleInfo, dockCommand, dockDeadLinkScript, dockScript, dockShortScript, fileInfo, sha256Hex, shellQuote } from "./dock-files";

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
    expect(dockScript("run", "http://s", sha)).toContain('dock.mjs" run "$@"');
    expect(dockScript("run", "http://s", sha)).not.toContain("--install");
    expect(dockScript("install", "http://s", sha)).toContain('dock.mjs" install "$@"');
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

  describe("without a Node of the system", () => {
    // A PATH with only the basic tools (no node), and a fake curl that serves what nodejs.org would.
    const os = { Linux: "linux", Darwin: "darwin" }[spawnSync("uname", ["-s"], { encoding: "utf8" }).stdout.trim() as "Linux" | "Darwin"];
    const cpu = { x86_64: "x64", arm64: "arm64", aarch64: "arm64" }[spawnSync("uname", ["-m"], { encoding: "utf8" }).stdout.trim() as "x86_64"];
    const name = `node-v22.99.0-${os}-${cpu}`;

    function setup(opts: { badNodeSum?: boolean } = {}) {
      const dir = tmp();
      const bin = join(dir, "bin");
      const serve = join(dir, "serve");
      mkdirSync(bin);
      mkdirSync(join(serve, name, "bin"), { recursive: true });
      for (const tool of ["uname", "grep", "head", "cut", "tar", "gzip", "mkdir", "rm", "mv", "ls", "cat", "basename", "cp", "sha256sum", "shasum", "sed", "tr"]) {
        const found = spawnSync("sh", ["-c", `command -v ${tool}`], { encoding: "utf8" }).stdout.trim();
        if (found) symlinkSync(found, join(bin, tool));
      }
      writeFileSync(join(serve, name, "bin", "node"), '#!/bin/sh\nif [ "$1" = "-p" ]; then echo 22; else echo "RAN $*"; fi\n', { mode: 0o755 });
      spawnSync("tar", ["-czf", join(serve, `${name}.tar.gz`), "-C", serve, name]);
      const tarSum = opts.badNodeSum ? "0".repeat(64) : createHash("sha256").update(readFileSync(join(serve, `${name}.tar.gz`))).digest("hex");
      writeFileSync(join(serve, "SHASUMS256.txt"), `${"1".repeat(64)}  ${name}.tar.xz\n${tarSum}  ${name}.tar.gz\n${"2".repeat(64)}  node-v22.99.0-linux-s390x.tar.gz\n`);
      const bundle = "console.log(1)\n";
      writeFileSync(join(serve, "dock.mjs"), bundle);
      writeFileSync(join(bin, "curl"), `#!/bin/sh\nwhile [ $# -gt 0 ]; do case "$1" in -o) out="$2" ;; http*) url="$1" ;; esac; shift; done\necho "$url" >> ${join(dir, "curl.log")}\ncp "${serve}/$(basename "$url")" "$out"\n`, { mode: 0o755 });
      const script = join(dir, "run.sh");
      writeFileSync(script, dockScript("run", "http://s/v1", sha256Hex(bundle)));
      const run = () => spawnSync("/bin/sh", [script, "CODE"], { cwd: dir, env: { ...process.env, PATH: bin, HOME: dir }, encoding: "utf8" });
      return { dir, run, log: () => (existsSync(join(dir, "curl.log")) ? readFileSync(join(dir, "curl.log"), "utf8") : "") };
    }

    it("downloads Node into the Dock's folder, checks it and runs the Dock with it", () => {
      const t = setup();
      const r = t.run();
      expect(r.stderr).toBe("");
      expect(r.status).toBe(0);
      expect(r.stdout).toContain("nothing is installed on this system");
      expect(r.stdout).toMatch(/RAN \S*ruthless-dock\/dock\.mjs run --data \S*ruthless-dock --server http:\/\/s\/v1 --code CODE/);
      expect(r.stdout).toMatch(/RAN \S*ruthless-dock\/dock\.mjs link --data \S*ruthless-dock/); // The dock command is made before the Dock starts.
      expect(existsSync(join(t.dir, "ruthless-dock", "node", "bin", "node"))).toBe(true);
      expect(existsSync(join(t.dir, "ruthless-dock", "node.download"))).toBe(false);
      expect(t.log()).toContain("https://nodejs.org/dist/latest-v22.x/SHASUMS256.txt");
    });

    it("reuses the Node it downloaded before", () => {
      const t = setup();
      t.run();
      const before = t.log().split("\n").filter((l) => l.includes("nodejs.org")).length;
      expect(t.run().status).toBe(0);
      expect(t.log().split("\n").filter((l) => l.includes("nodejs.org")).length).toBe(before);
    });

    it("refuses a Node download that does not match the checksum", () => {
      const t = setup({ badNodeSum: true });
      const r = t.run();
      expect(r.status).toBe(1);
      expect(r.stderr).toContain("does not match the checksum nodejs.org gave");
      expect(existsSync(join(t.dir, "ruthless-dock", "node"))).toBe(false);
      expect(existsSync(join(t.dir, "ruthless-dock", "dock.mjs"))).toBe(false);
    });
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

describe("commands per system", () => {
  const made = dockCommands("http://192.168.1.5:3010", "f".repeat(64), "ABCD-EFGH-JKMN");

  it("check the script with each system's own tool", () => {
    expect(made.linux.run).toContain("| sha256sum -c - &&");
    expect(made.macos.run).toContain("| shasum -a 256 -c - &&");
    expect(made.macos.run).toBe(made.linux.run.replace("sha256sum -c -", "shasum -a 256 -c -"));
    expect(made.linux.install).toContain("/v1/dock/install.sh");
  });

  it("give a setup link without http://, which browsers and curl assume, and keep https://", () => {
    expect(made.link).toBe("192.168.1.5:3010/d/ABCD-EFGH-JKMN");
    expect(dockCommands("https://dock.example.test", "f".repeat(64), "ABCD-EFGH-JKMN").link).toBe("https://dock.example.test/d/ABCD-EFGH-JKMN");
  });
});

describe("what a setup link gives curl", () => {
  /** Runs the script piped, as `curl ... | sh` does, with a fake curl that serves a script printing how it was started. */
  const piped = (script: string, args: string[] = []) => {
    const dir = tmp();
    const bin = join(dir, "bin");
    mkdirSync(bin);
    writeFileSync(join(bin, "curl"), '#!/bin/sh\nwhile [ $# -gt 0 ]; do case "$1" in -o) out="$2" ;; http*) url="$1" ;; esac; shift; done\necho "echo ran $url with \\$1" > "$out"\n', { mode: 0o755 });
    return spawnSync("sh", ["-s", ...args], { input: script, cwd: dir, env: { ...process.env, PATH: `${bin}:${process.env.PATH}`, TMPDIR: dir }, encoding: "utf8" });
  };

  it("runs the Dock with the code, or installs it when asked", () => {
    const script = dockShortScript("http://s:1", "ABCD-EFGH-JKMN");
    expect(piped(script).stdout.trim()).toBe("ran http://s:1/v1/dock/run.sh with ABCD-EFGH-JKMN");
    expect(piped(script, ["install"]).stdout.trim()).toBe("ran http://s:1/v1/dock/install.sh with ABCD-EFGH-JKMN");
  });

  it("says why when the link is dead, and fails", () => {
    const r = piped(dockDeadLinkScript("this setup link was used or has expired."));
    expect(r.status).toBe(1);
    expect(r.stderr.trim()).toBe("Ruthless Dock: this setup link was used or has expired.");
  });
});
