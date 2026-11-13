// Talks to adb by running its binary: the one on the computer if there is one, otherwise Google's platform-tools,
// downloaded into the Dock's own folder.
import { execFile } from "node:child_process";
import { accessSync, constants, existsSync, mkdirSync, rmSync } from "node:fs";
import { delimiter, join } from "node:path";
import { extractZip } from "./zip";
import { parseDevices } from "./parse";
import { AdbError, type Adb, type AdbDevice, type ShellResult } from "./types";
import { log } from "../log";

/** Not adb's usual 5037, so this server does not disturb (or get disturbed by) another adb on the same computer. */
export const DOCK_ADB_PORT = 5038;

const PLATFORM_TOOLS: Record<string, string> = {
  linux: "linux",
  darwin: "darwin",
  win32: "windows",
};

const exe = process.platform === "win32" ? "adb.exe" : "adb";

/** The first `adb` on the PATH, or null. */
export function findOnPath(path = process.env.PATH ?? ""): string | null {
  for (const dir of path.split(delimiter)) {
    if (!dir) continue;
    const candidate = join(dir, exe);
    try {
      accessSync(candidate, constants.X_OK);
      return candidate;
    } catch {
      // Not here.
    }
  }
  return null;
}

function run(bin: string, args: string[], env: NodeJS.ProcessEnv, timeoutMs: number): Promise<ShellResult> {
  return new Promise((resolve) => {
    execFile(bin, args, { env, timeout: timeoutMs, maxBuffer: 32 * 1024 * 1024, encoding: "utf8" }, (err, stdout, stderr) => {
      const out = `${stdout}${stderr}`;
      if (!err) return resolve({ code: 0, out });
      const e = err as NodeJS.ErrnoException & { killed?: boolean; code?: number | string };
      if (e.killed) return resolve({ code: -1, out: `${out}\n(timed out)` });
      resolve({ code: typeof e.code === "number" ? e.code : 1, out: out || e.message });
    });
  });
}

export class RealAdb implements Adb {
  private bin = "";
  private env: NodeJS.ProcessEnv;

  constructor(private readonly dataDir: string, private readonly port = DOCK_ADB_PORT) {
    // adb keeps its key (and so which tablets have allowed it) in $HOME/.android. A folder of the Dock's own means the
    // tablets stay allowed across restarts without touching the user's own adb key.
    const home = join(dataDir, "adb-home");
    mkdirSync(home, { recursive: true });
    const { ADB_SERVER_SOCKET: _other, ...env } = process.env; // Another adb's socket setting must not redirect ours.
    this.env = { ...env, HOME: home, USERPROFILE: home, ANDROID_ADB_SERVER_PORT: String(port) };
  }

  private args(...rest: string[]): string[] {
    return ["-P", String(this.port), ...rest];
  }

  async ensure(): Promise<{ version: string; source: "system" | "downloaded" }> {
    let source: "system" | "downloaded" = "system";
    let bin = findOnPath();
    if (!bin) {
      const own = join(this.dataDir, "platform-tools", exe);
      if (!existsSync(own)) await this.download();
      bin = own;
      source = "downloaded";
    }
    this.bin = bin;
    const start = await run(bin, this.args("start-server"), this.env, 30_000);
    if (start.code !== 0) throw new AdbError(`adb would not start: ${start.out.trim()}`);
    const v = await run(bin, this.args("version"), this.env, 10_000);
    return { version: v.out.split("\n")[0]?.trim() || "adb", source };
  }

  private async download(): Promise<void> {
    const os = PLATFORM_TOOLS[process.platform];
    if (!os) throw new AdbError(`No adb found, and this system (${process.platform}) has no platform-tools download. Install adb and run the Dock again.`);
    const url = `https://dl.google.com/android/repository/platform-tools-latest-${os}.zip`;
    log(`adb was not found on this computer. Downloading Google's platform-tools (about 10 MB) from ${url} ...`);
    const res = await fetch(url, { signal: AbortSignal.timeout(5 * 60_000) }).catch((e: unknown) => {
      throw new AdbError(`Could not download adb: ${e instanceof Error ? e.message : e}. Install adb and run the Dock again.`);
    });
    if (!res.ok) throw new AdbError(`Could not download adb: ${res.status}. Install adb and run the Dock again.`);
    const zip = Buffer.from(await res.arrayBuffer());
    rmSync(join(this.dataDir, "platform-tools"), { recursive: true, force: true });
    extractZip(zip, this.dataDir);
    if (!existsSync(join(this.dataDir, "platform-tools", exe))) throw new AdbError("The platform-tools download did not contain adb.");
    log("adb is ready.");
  }

  async devices(): Promise<AdbDevice[]> {
    const r = await run(this.bin, this.args("devices"), this.env, 15_000);
    if (r.code !== 0) throw new AdbError(r.out.trim() || "adb devices failed");
    return parseDevices(r.out);
  }

  async shell(serial: string, command: string, opts: { timeoutMs?: number } = {}): Promise<ShellResult> {
    return run(this.bin, this.args("-s", serial, "shell", command), this.env, opts.timeoutMs ?? 30_000);
  }

  async install(serial: string, apkPath: string): Promise<string> {
    const r = await run(this.bin, this.args("-s", serial, "install", "-r", apkPath), this.env, 10 * 60_000);
    if (r.code !== 0 || !/\bSuccess\b/.test(r.out)) throw new AdbError(r.out.trim() || "adb install failed");
    return r.out.trim();
  }

  async uninstall(serial: string, packageName: string): Promise<string> {
    const r = await run(this.bin, this.args("-s", serial, "uninstall", packageName), this.env, 2 * 60_000);
    if (r.code !== 0 || !/\bSuccess\b/.test(r.out)) throw new AdbError(r.out.trim() || "adb uninstall failed");
    return r.out.trim();
  }

  async stop(): Promise<void> {
    if (this.bin) await run(this.bin, this.args("kill-server"), this.env, 10_000);
  }
}
