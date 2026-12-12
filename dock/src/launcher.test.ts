import { execFileSync } from "node:child_process";
import { existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { LAUNCHER_MARK, launcherScript, linkLauncher, unlinkLauncher } from "./launcher";

const dirs: string[] = [];
afterEach(() => {
  for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true });
});
const tmp = () => {
  const d = mkdtempSync(join(tmpdir(), "dock-launcher-"));
  dirs.push(d);
  return d;
};

/** A fake home with a Dock data folder, and a PATH with some folders in it. */
function setup(pathDirs: string[] = []) {
  const home = tmp();
  const dataDir = join(home, "data");
  mkdirSync(dataDir);
  const messages: string[] = [];
  const base = { dataDir, node: "/n/node", bundle: join(dataDir, "dock.mjs"), home, isRoot: false, env: { PATH: pathDirs.join(":") }, say: (t: string) => messages.push(t) };
  return { home, dataDir, messages, base };
}

describe("the launcher script", () => {
  it("runs the Dock with its Node and its data folder, and passes the arguments on", () => {
    const home = tmp();
    const node = join(home, "node");
    writeFileSync(node, '#!/bin/sh\necho "data=$RUTHLESS_DOCK_DATA args=$*"\n', { mode: 0o755 });
    const file = join(home, "dock");
    writeFileSync(file, launcherScript({ node, bundle: "/b/dock.mjs", dataDir: "/it's/data" }), { mode: 0o755 });
    expect(execFileSync(file, ["status", "-x"], { encoding: "utf8" }).trim()).toBe("data=/it's/data args=/b/dock.mjs status -x");
  });
});

describe("linkLauncher", () => {
  it("makes `dock` in ~/.local/bin and says how to put the folder on the PATH when it is not there", () => {
    const t = setup();
    const r = linkLauncher(t.base);
    expect(r).toEqual({ path: join(t.home, ".local", "bin", "dock"), name: "dock", onPath: false });
    expect(readFileSync(r!.path, "utf8")).toContain(LAUNCHER_MARK);
    expect(readFileSync(join(t.dataDir, "launcher"), "utf8")).toBe(r!.path);
    expect(t.messages.join("\n")).toContain("not on your PATH");
    expect(t.messages.join("\n")).toContain(".profile");
  });

  it("stays quiet about the PATH when the folder is on it", () => {
    const home = tmp();
    const t = setup([join(home, ".local", "bin")]);
    const r = linkLauncher({ ...t.base, home });
    expect(r?.onPath).toBe(true);
    expect(t.messages.join("\n")).not.toContain("PATH yet");
  });

  it("calls it ruthless-dock when another command is already called dock", () => {
    const other = tmp();
    writeFileSync(join(other, "dock"), "#!/bin/sh\n", { mode: 0o755 });
    const t = setup([other]);
    expect(linkLauncher(t.base)?.name).toBe("ruthless-dock");
  });

  it("gives up, and says so, when both names are taken, and never overwrites those commands", () => {
    const other = tmp();
    for (const n of ["dock", "ruthless-dock"]) writeFileSync(join(other, n), "#!/bin/sh\n# mine\n", { mode: 0o755 });
    const t = setup([other]);
    expect(linkLauncher(t.base)).toBeNull();
    expect(t.messages.join("\n")).toContain("Could not make a dock command");
    expect(readFileSync(join(other, "dock"), "utf8")).toContain("# mine");
  });

  it("replaces its own earlier launcher", () => {
    const t = setup();
    const first = linkLauncher(t.base)!;
    const second = linkLauncher({ ...t.base, node: "/other/node" })!;
    expect(second.path).toBe(first.path);
    expect(readFileSync(second.path, "utf8")).toContain("/other/node");
  });

  it("uses /usr/local/bin as root", () => {
    const t = setup();
    const messages: string[] = [];
    // Not written for real: only the choice of place is checked, through the failure it gives in a sandbox.
    const r = linkLauncher({ ...t.base, isRoot: true, say: (m) => messages.push(m) });
    if (r) {
      expect(r.path).toBe("/usr/local/bin/dock");
      rmSync(r.path, { force: true });
    } else expect(messages.join("\n")).toContain("/usr/local/bin");
  });

  it("does not throw when it cannot write", () => {
    const t = setup();
    writeFileSync(join(t.home, ".local"), "a file where a folder should be");
    expect(linkLauncher(t.base)).toBeNull();
    expect(t.messages.join("\n")).toContain("Could not make the dock command");
  });
});

describe("unlinkLauncher", () => {
  it("removes the launcher this folder made, and its record", () => {
    const t = setup();
    const r = linkLauncher(t.base)!;
    unlinkLauncher(t.dataDir);
    expect(existsSync(r.path)).toBe(false);
    expect(existsSync(join(t.dataDir, "launcher"))).toBe(false);
  });

  it("leaves a launcher that was since made for another folder", () => {
    const a = setup();
    const r = linkLauncher(a.base)!;
    const otherData = join(a.home, "data2");
    mkdirSync(otherData);
    linkLauncher({ ...a.base, dataDir: otherData }); // Takes over the same command.
    unlinkLauncher(a.dataDir);
    expect(existsSync(r.path)).toBe(true);
  });

  it("leaves a command that is not ours", () => {
    const t = setup();
    const foreign = join(t.home, "dock");
    writeFileSync(foreign, "#!/bin/sh\n");
    writeFileSync(join(t.dataDir, "launcher"), foreign);
    unlinkLauncher(t.dataDir);
    expect(existsSync(foreign)).toBe(true);
  });

  it("is fine with nothing to remove", () => {
    expect(() => unlinkLauncher(setup().dataDir)).not.toThrow();
  });
});
