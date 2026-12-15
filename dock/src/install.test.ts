import { execFileSync } from "node:child_process";
import { mkdirSync, mkdtempSync, readFileSync, readdirSync, rmSync, writeFileSync, existsSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, describe, expect, it } from "vitest";
import { installService, SERVICE_FILE, SUDOERS_FILE, sudoersFile, UDEV_FILE, UNINSTALL_SCRIPT, udevRule, uninstallScript, unitFile, type Exec } from "./install";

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
    expect(u).toContain('ExecStart="/usr/bin/node" "/h/d/dock.mjs" run --data "/h/d" --no-tui');
    expect(u).toContain("RestartPreventExitStatus=3");
    expect(u).toContain("Environment=RUTHLESS_DOCK_SERVICE=1");
    expect(u).toContain("WantedBy=multi-user.target");
  });
});

describe("the uninstaller", () => {
  const script = uninstallScript("/home/dock/.local/share/ruthless-dock");

  it("takes the service away, and only with --service-only leaves the Dock's files to the Dock", () => {
    expect(script).toContain("DIR='/home/dock/.local/share/ruthless-dock'");
    expect(script).toContain("systemctl disable ruthless-dock");
    expect(script).toContain(`rm -f '${SERVICE_FILE}' '${SUDOERS_FILE}'`);
    expect(script.indexOf('"--service-only"')).toBeLessThan(script.indexOf("systemctl stop ruthless-dock"));
    expect(script.indexOf('"--service-only"')).toBeLessThan(script.indexOf("rmdir"));
  });

  it("only deletes named files in the Dock's folder, and not through a symlink", () => {
    expect(script).toContain("for f in dock.json dock.json.tmp acks.json acks.json.tmp dock.log dock.mjs dock.mjs.bak dock.new.mjs status.json status.json.tmp launcher;");
    expect(script).toContain("for d in adb-home apk platform-tools node node.download;");
    expect(script).toContain('[ ! -L "$DIR" ]');
    expect(script).not.toMatch(/rm -rf "\$DIR"/);
  });

  it("refuses to run as anyone but root", () => {
    expect(script).toContain('[ "$(id -u)" -eq 0 ]');
  });

  it("is valid sh, also with a path that has a quote in it", () => {
    for (const dir of ["/h/ruthless-dock", "/h/it's here/ruthless-dock"]) {
      const f = join(tmp(), "u.sh");
      writeFileSync(f, uninstallScript(dir));
      expect(() => execFileSync("sh", ["-n", f])).not.toThrow();
    }
  });

  it("lets the Dock's user run it with no password with --service-only, and nothing else", () => {
    expect(sudoersFile("dock")).toBe(`dock ALL=(root) NOPASSWD: ${UNINSTALL_SCRIPT} --service-only\n`);
  });

  it("takes away the dock command when it is still the Dock's own, but not with --service-only and not a command that is not", () => {
    const root = tmp();
    const dir = join(root, "data");
    const bin = join(root, "bin");
    mkdirSync(bin);
    mkdirSync(dir);
    writeFileSync(join(bin, "systemctl"), "#!/bin/sh\n", { mode: 0o755 });
    writeFileSync(join(bin, "id"), "#!/bin/sh\necho 0\n", { mode: 0o755 });
    const launcher = join(root, "dock");
    const env = { ...process.env, PATH: `${bin}:${process.env.PATH}` };
    const run = (flag?: string) => {
      const f = join(root, "u.sh");
      writeFileSync(f, uninstallScript(dir, launcher).replace(`'${SERVICE_FILE}' '${SUDOERS_FILE}'`, `'${join(root, "unit")}' '${join(root, "sudoers")}'`).replace(`'${UDEV_FILE}'`, `'${join(root, "udev")}'`), { mode: 0o755 });
      execFileSync("sh", flag ? [f, flag] : [f], { env });
    };
    writeFileSync(launcher, "#!/bin/sh\n# Ruthless Dock launcher. Written by the Dock.\n");
    run("--service-only");
    expect(existsSync(launcher)).toBe(true);
    run();
    expect(existsSync(launcher)).toBe(false);
    writeFileSync(launcher, "#!/bin/sh\n# somebody else's dock\n");
    run();
    expect(existsSync(launcher)).toBe(true);
  });

  it("is valid sh with a launcher path that has a quote in it", () => {
    const f = join(tmp(), "u.sh");
    writeFileSync(f, uninstallScript("/h/ruthless-dock", "/h/it's/dock"));
    expect(() => execFileSync("sh", ["-n", f])).not.toThrow();
  });

  it("runs end to end in a sandbox: --service-only keeps the files, a plain run deletes them", () => {
    // A fake root, systemctl and the paths of a real install, all inside a temp folder.
    const root = tmp();
    const dir = join(root, "data");
    const bin = join(root, "bin");
    mkdirSync(bin);
    mkdirSync(join(dir, "adb-home"), { recursive: true });
    for (const f of ["dock.json", "dock.mjs", "dock.log", "keep-me.txt"]) writeFileSync(join(dir, f), "x");
    const unit = join(root, "unit.service"), sudoers = join(root, "sudoers");
    writeFileSync(unit, "u");
    writeFileSync(sudoers, "s");
    writeFileSync(join(bin, "systemctl"), `#!/bin/sh\necho "$@" >> '${join(root, "calls")}'\n`, { mode: 0o755 });
    writeFileSync(join(bin, "id"), "#!/bin/sh\necho 0\n", { mode: 0o755 });
    const make = () => {
      const f = join(root, "uninstall.sh");
      writeFileSync(f, uninstallScript(dir).replace(`'${SERVICE_FILE}' '${SUDOERS_FILE}'`, `'${unit}' '${sudoers}'`).replace(`'${UDEV_FILE}'`, `'${join(root, "udev")}'`), { mode: 0o755 });
      return f;
    };
    const env = { ...process.env, PATH: `${bin}:${process.env.PATH}` };

    const first = make();
    execFileSync("sh", [first, "--service-only"], { env });
    expect(existsSync(unit) || existsSync(sudoers)).toBe(false);
    expect(existsSync(first)).toBe(false); // It removes itself.
    expect(existsSync(join(dir, "dock.json"))).toBe(true); // The Dock deletes its own files.
    expect(readFileSync(join(root, "calls"), "utf8")).not.toContain("stop");

    writeFileSync(unit, "u");
    const second = make();
    execFileSync("sh", [second], { env });
    expect(readdirSync(dir)).toEqual(["keep-me.txt"]); // Only the Dock's own files go; the folder stays while something else is in it.
    expect(readFileSync(join(root, "calls"), "utf8")).toContain("stop ruthless-dock");
  });
});

describe("installService", () => {
  const base = (over: Parameters<typeof installService>[0]) => ({ platform: "linux" as const, user: "dock", node: "/usr/bin/node", say: () => {}, link: () => null, ...over });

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
      `sudo tee ${UNINSTALL_SCRIPT} <<#!/bin/sh`,
      `sudo chmod 0755 ${UNINSTALL_SCRIPT}`,
      `sudo tee ${SUDOERS_FILE}.new <<dock ALL=(root) NOPASSWD: ${UNINSTALL_SCRIPT} --service-only`,
      `sudo chmod 0440 ${SUDOERS_FILE}.new`,
      `sudo visudo -cf ${SUDOERS_FILE}.new`,
      `sudo mv ${SUDOERS_FILE}.new ${SUDOERS_FILE}`,
      `sudo tee ${UDEV_FILE} <<# Written by \`dock install\`: lets the Ruthless Dock open devices that have USB debugging on.`,
      "sudo udevadm control --reload-rules",
      "sudo udevadm trigger --subsystem-match=usb",
      "sudo udevadm settle --timeout=10",
      "sudo systemctl daemon-reload",
      "sudo systemctl enable ruthless-dock",
      "beforeStart",
      "sudo systemctl restart ruthless-dock",
    ]);
  });

  it("lets the Dock's user open any device with adb over USB, and still installs where that cannot be set up", async () => {
    expect(udevRule("kit")).toContain('SUBSYSTEM=="usb", ENV{ID_USB_INTERFACES}=="*:ff4201:*", OWNER="kit", MODE="0660"\n');
    const dir = preview();
    const calls: string[] = [];
    await installService(base({ dataDir: dir, bundle: join(dir, "dock.mjs"), target: dir, isRoot: true, exec: (c, a) => { calls.push(c); if (c === "udevadm") throw new Error("no udev"); } }));
    expect(calls.at(-1)).toBe("systemctl");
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
    await installService(base({ dataDir: from, bundle: join(from, "dock.mjs"), target, isRoot: true, exec: (_c, a, input) => { if (input && a[0] === SERVICE_FILE) unit = input; } }));
    expect(unit).toContain(`"${join(target, "dock.mjs")}" run --data "${target}"`);
  });

  it("makes the dock command for the installed folder, and gives the service its own copy of a Node the Dock downloaded", async () => {
    const from = preview();
    mkdirSync(join(from, "node", "bin"), { recursive: true });
    writeFileSync(join(from, "node", "bin", "node"), "#!/bin/sh\n");
    const target = join(tmp(), "inst");
    let unit = "";
    const linked: Array<{ dataDir: string; node: string; bundle: string }> = [];
    await installService(base({
      dataDir: from, bundle: join(from, "dock.mjs"), target, isRoot: true, node: join(from, "node", "bin", "node"),
      link: (o) => { linked.push({ dataDir: o.dataDir, node: o.node, bundle: o.bundle }); return null; },
      exec: (_c, a, input) => { if (input && a[0] === SERVICE_FILE) unit = input; },
    }));
    expect(existsSync(join(target, "node", "bin", "node"))).toBe(true);
    expect(unit).toContain(`ExecStart="${join(target, "node", "bin", "node")}"`);
    expect(linked).toEqual([{ dataDir: target, node: join(target, "node", "bin", "node"), bundle: join(target, "dock.mjs") }]);
  });

  it("puts the launcher's path in the uninstaller, and only says it made the launcher when it is a new folder", async () => {
    const from = preview();
    const target = join(tmp(), "inst");
    let script = "";
    const said: string[] = [];
    const link = (o: { say?: (t: string) => void }) => { o.say?.("made the dock command"); return { path: "/h/.local/bin/dock", name: "dock", onPath: true }; };
    await installService(base({ dataDir: from, bundle: join(from, "dock.mjs"), target, isRoot: true, link, say: (t) => said.push(t), exec: (_c, a, input) => { if (input && a[0] === UNINSTALL_SCRIPT) script = input; } }));
    expect(script).toContain("LAUNCHER='/h/.local/bin/dock'");
    expect(said).toContain("made the dock command");
    said.length = 0;
    await installService(base({ dataDir: target, bundle: join(target, "dock.mjs"), target, isRoot: true, link, say: (t) => said.push(t), exec: () => {} }));
    expect(said).not.toContain("made the dock command"); // The script that ran this already said it.
  });

  it("leaves a Node of the system where it is", async () => {
    const from = preview();
    const target = join(tmp(), "inst");
    let unit = "";
    await installService(base({ dataDir: from, bundle: join(from, "dock.mjs"), target, isRoot: true, exec: (_c, a, input) => { if (input && a[0] === SERVICE_FILE) unit = input; } }));
    expect(unit).toContain('ExecStart="/usr/bin/node"');
    expect(existsSync(join(target, "node"))).toBe(false);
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
