import { mkdtempSync, rmSync, statSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { parseArgs } from "./args";
import { cleanServerUrl, loadConfig, saveConfig } from "./config";

const dirs: string[] = [];
afterEach(() => {
  for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true });
});
const tmp = () => {
  const d = mkdtempSync(join(tmpdir(), "dock-config-"));
  dirs.push(d);
  return d;
};

describe("config", () => {
  it("saves privately and loads what it saved", () => {
    const dir = join(tmp(), "data");
    const c = { serverUrl: "http://s:3010", dockId: "d", dockToken: "secret", name: "Hall" };
    saveConfig(dir, c);
    expect(loadConfig(dir)).toEqual(c);
    expect(statSync(join(dir, "dock.json")).mode & 0o077).toBe(0);
  });

  it("is not paired when the file is missing or broken", () => {
    const dir = tmp();
    expect(loadConfig(dir)).toBeNull();
    writeFileSync(join(dir, "dock.json"), "{nope");
    expect(loadConfig(dir)).toBeNull();
  });

  it("cleans a typed Server address", () => {
    expect(cleanServerUrl(" 192.168.1.5:3010/ ")).toBe("http://192.168.1.5:3010");
    expect(cleanServerUrl("https://ruthless.example.com/base/")).toBe("https://ruthless.example.com/base");
    expect(cleanServerUrl("ftp://x")).toBeNull();
    expect(cleanServerUrl("http://u:p@x")).toBeNull();
  });
});

describe("arguments", () => {
  it("reads the options", () => {
    expect(parseArgs(["--server", "http://s", "--code", "ABCD", "--data", "/d", "--pair-only", "--install", "--no-tui", "--name", "Hall"])).toEqual({
      server: "http://s", code: "ABCD", data: "/d", name: "Hall", pairOnly: true, install: true, noTui: true, help: false, version: false,
    });
  });

  it("complains about what it does not know", () => {
    expect(() => parseArgs(["--nope"])).toThrow(/Unknown option/);
    expect(() => parseArgs(["--code"])).toThrow(/needs a value/);
  });
});
