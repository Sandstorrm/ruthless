import { existsSync, mkdirSync, mkdtempSync, readdirSync, rmSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { UNINSTALL_SCRIPT } from "./install";
import { checkUninstall, deleteDockFiles, removeDock } from "./uninstall";

const dirs: string[] = [];
afterEach(() => { for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true }); });
function folder(extra: string[] = []) {
  const d = mkdtempSync(join(tmpdir(), "dock-rm-"));
  dirs.push(d);
  const dir = join(d, "ruthless-dock");
  mkdirSync(join(dir, "adb-home", ".android"), { recursive: true });
  mkdirSync(join(dir, "apk"), { recursive: true });
  for (const f of ["dock.json", "acks.json", "dock.log", "dock.mjs", "dock.mjs.bak", ...extra]) writeFileSync(join(dir, f), "x");
  return dir;
}

describe("deleteDockFiles", () => {
  it("deletes the Dock's own files and its folder", () => {
    const dir = folder();
    deleteDockFiles(dir);
    expect(existsSync(dir)).toBe(false);
  });

  it("leaves anything else in the folder alone, and the folder with it", () => {
    const dir = folder(["notes.txt"]);
    deleteDockFiles(dir);
    expect(readdirSync(dir)).toEqual(["notes.txt"]);
  });

  it("does not mind a folder that is already gone", () => {
    expect(() => deleteDockFiles(join(tmpdir(), "no-such-dock-folder"))).not.toThrow();
  });
});

describe("checkUninstall", () => {
  const dir = "/x";
  it("lets a preview go: it only has its own files", async () => {
    await expect(checkUninstall({ dataDir: dir, service: false, run: async () => { throw new Error("must not run"); } })).resolves.toBeUndefined();
  });

  it("lets a service go when sudo allows the uninstaller with no password", async () => {
    const ran: string[][] = [];
    await checkUninstall({ dataDir: dir, service: true, isRoot: false, scriptExists: () => true, run: async (c, a) => { ran.push([c, ...a]); } });
    expect(ran).toEqual([["sudo", "-n", "-l", UNINSTALL_SCRIPT, "--service-only"]]);
  });

  it("tells a service installed before this to run dock install, when there is no uninstaller or sudo says no", async () => {
    await expect(checkUninstall({ dataDir: dir, service: true, isRoot: false, scriptExists: () => false, run: async () => {} })).rejects.toThrow(/dock install` once/);
    await expect(checkUninstall({ dataDir: dir, service: true, isRoot: false, scriptExists: () => true, run: async () => { throw new Error("a password is required"); } })).rejects.toThrow(/dock install` once/);
  });

  it("needs no sudo as root", async () => {
    await expect(checkUninstall({ dataDir: dir, service: true, isRoot: true, scriptExists: () => true, run: async () => { throw new Error("must not run"); } })).resolves.toBeUndefined();
  });
});

describe("removeDock", () => {
  it("a service: the root uninstaller runs with --service-only first, then the files go", async () => {
    const dir = folder();
    const ran: string[][] = [];
    await removeDock({ dataDir: dir, service: true, isRoot: false, run: async (c, a) => { ran.push([c, ...a]); expect(existsSync(join(dir, "dock.json"))).toBe(true); } });
    expect(ran).toEqual([["sudo", "-n", UNINSTALL_SCRIPT, "--service-only"]]);
    expect(existsSync(dir)).toBe(false);
  });

  it("when the uninstaller fails nothing is deleted", async () => {
    const dir = folder();
    await expect(removeDock({ dataDir: dir, service: true, isRoot: false, run: async () => { throw new Error("sudo: a password is required"); } })).rejects.toThrow(/password/);
    expect(existsSync(join(dir, "dock.json"))).toBe(true);
  });

  it("a preview: only the files go, no commands run", async () => {
    const dir = folder();
    await removeDock({ dataDir: dir, service: false, run: async () => { throw new Error("must not run"); } });
    expect(existsSync(dir)).toBe(false);
  });
});
