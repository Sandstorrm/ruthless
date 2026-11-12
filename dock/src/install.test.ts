import { mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync, existsSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { installService, SERVICE_FILE, unitFile, type Exec } from "./install";

const dirs: string[] = [];
afterEach(() => {
  for (const d of dirs.splice(0)) rmSync(d, { recursive: true, force: true });
});
const tmp = () => {
  const d = mkdtempSync(join(tmpdir(), "dock-install-"));
  dirs.push(d);
  return d;
};

/** A preview folder with a bundle, a pairing and an adb key. */
function preview() {
  const dir = tmp();
  writeFileSync(join(dir, "dock.mjs"), "// bundle");
  writeFileSync(join(dir, "dock.json"), '{"dockToken":"secret"}');
  mkdirSync(join(dir, "adb-home", ".android"), { recursive: true });
  writeFileSync(join(dir, "adb-home", ".android", "adbkey"), "key");
  return dir;
}

describe("unitFile", () => {
  it("runs the bundle as the user, without the interface, and not again once revoked", () => {
    const u = unitFile({ node: "/usr/bin/node", bundle: "/h/d/dock.mjs", dir: "/h/d", user: "dock" });
    expect(u).toContain("User=dock");
    expect(u).toContain('ExecStart="/usr/bin/node" "/h/d/dock.mjs" --data "/h/d" --no-tui');
    expect(u).toContain("RestartPreventExitStatus=3");
    expect(u).toContain("WantedBy=multi-user.target");
  });
});

describe("installService", () => {
  const base = (over: Parameters<typeof installService>[0]) => ({ platform: "linux" as const, user: "dock", node: "/usr/bin/node", say: () => {}, ...over });

  it("copies the Dock with its pairing and key, writes the unit, enables it, stops the preview, then starts the service", async () => {
    const from = preview();
    const target = join(tmp(), "ruthless-dock");
    const calls: string[] = [];
    const exec: Exec = (cmd, args, input) => calls.push([cmd, ...args].join(" ") + (input ? ` <<${input.split("\n")[0]}` : ""));
    await installService(base({
      dataDir: from, bundle: join(from, "dock.mjs"), target, exec, isRoot: false, beforeStart: () => { calls.push("beforeStart"); },
    }));
    expect(readFileSync(join(target, "dock.mjs"), "utf8")).toBe("// bundle");
    expect(readFileSync(join(target, "dock.json"), "utf8")).toContain("secret");
    expect(readFileSync(join(target, "adb-home", ".android", "adbkey"), "utf8")).toBe("key");
    expect(calls).toEqual([
      `sudo tee ${SERVICE_FILE} <<[Unit]`,
      "sudo systemctl daemon-reload",
      "sudo systemctl enable ruthless-dock",
      "beforeStart",
      "sudo systemctl restart ruthless-dock",
    ]);
  });

  it("does not use sudo as root, and does not copy a Dock onto itself", async () => {
    const dir = preview();
    const calls: string[] = [];
    await installService(base({ dataDir: dir, bundle: join(dir, "dock.mjs"), target: dir, exec: (c, a) => calls.push([c, ...a].join(" ")), isRoot: true }));
    expect(calls[0]).toBe(`tee ${SERVICE_FILE}`);
    expect(calls.every((c) => !c.startsWith("sudo"))).toBe(true);
    expect(readFileSync(join(dir, "dock.json"), "utf8")).toContain("secret");
  });

  it("puts the installed folder's own paths in the unit", async () => {
    const from = preview();
    const target = join(tmp(), "inst");
    let unit = "";
    await installService(base({ dataDir: from, bundle: join(from, "dock.mjs"), target, isRoot: true, exec: (_c, _a, input) => { if (input) unit = input; } }));
    expect(unit).toContain(`"${join(target, "dock.mjs")}" --data "${target}"`);
  });

  it("refuses off Linux, and when a command fails it stops before starting anything", async () => {
    const from = preview();
    await expect(installService(base({ dataDir: from, bundle: join(from, "dock.mjs"), target: join(tmp(), "x"), platform: "darwin" }))).rejects.toThrow(/Linux with systemd/);
    const calls: string[] = [];
    let before = false;
    await expect(installService(base({
      dataDir: from, bundle: join(from, "dock.mjs"), target: join(tmp(), "y"), isRoot: true, beforeStart: () => { before = true; },
      exec: (c, a) => { calls.push(`${c} ${a[0]}`); if (a[0] === "enable") throw new Error("systemctl failed"); },
    }))).rejects.toThrow(/systemctl failed/);
    expect(before).toBe(false);
    expect(calls).not.toContain("systemctl restart");
    expect(existsSync(join(from, "dock.mjs"))).toBe(true);
  });
});
