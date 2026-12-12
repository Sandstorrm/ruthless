import { describe, expect, it } from "vitest";
import { parseArgs } from "./args";
import { helpText } from "./help";

describe("arguments", () => {
  it("runs when no command is given", () => {
    expect(parseArgs([]).command).toBe("run");
    expect(parseArgs(["--no-tui"])).toMatchObject({ command: "run", noTui: true });
  });

  it("reads a command and its options in any order", () => {
    expect(parseArgs(["install", "--server", "http://s", "--code", "ABCD", "--data", "/d", "--name", "Hall"])).toMatchObject({
      command: "install", server: "http://s", code: "ABCD", data: "/d", name: "Hall",
    });
    expect(parseArgs(["run", "--data", "/d", "--server", "http://s"])).toMatchObject({ command: "run", data: "/d", server: "http://s" });
  });

  it("reads the options of logs and uninstall", () => {
    expect(parseArgs(["logs", "-n", "20", "-f"])).toMatchObject({ command: "logs", lines: 20, follow: true });
    expect(parseArgs(["logs"])).toMatchObject({ lines: 50, follow: false });
    expect(parseArgs(["uninstall", "--yes"])).toMatchObject({ command: "uninstall", yes: true });
  });

  it("answers help for a command in three ways", () => {
    expect(parseArgs(["help"])).toMatchObject({ command: "help" });
    expect(parseArgs(["help"]).topic).toBeUndefined();
    expect(parseArgs(["help", "status"])).toMatchObject({ command: "help", topic: "status" });
    expect(parseArgs(["status", "--help"])).toMatchObject({ command: "help", topic: "status" });
    expect(parseArgs(["-h"])).toMatchObject({ command: "help" });
    expect(parseArgs(["-h"]).topic).toBeUndefined();
  });

  it("does not know the old flags", () => {
    for (const old of ["--pair-only", "--install", "--version"]) expect(() => parseArgs([old])).toThrow(/Unknown option/);
  });

  it("complains about what it does not know", () => {
    expect(() => parseArgs(["frobnicate"])).toThrow(/Unknown command frobnicate/);
    expect(() => parseArgs(["run", "--nope"])).toThrow(/Unknown option/);
    expect(() => parseArgs(["pair", "--code"])).toThrow(/needs a value/);
    expect(() => parseArgs(["logs", "-n", "x"])).toThrow(/whole number/);
    expect(() => parseArgs(["status", "extra"])).toThrow(/Unexpected extra/);
    expect(() => parseArgs(["help", "nope"])).toThrow(/Unknown command nope/);
  });
});

describe("help", () => {
  it("lists every command, and gives each its own page", () => {
    const all = helpText();
    for (const c of ["run", "status", "logs", "pair", "install", "uninstall", "start", "stop", "restart", "link", "version", "help"]) expect(all).toContain(`  ${c} `);
    expect(helpText("status")).toContain("Usage: dock status");
    expect(helpText("logs")).toContain("-f");
  });
});
