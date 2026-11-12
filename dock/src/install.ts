// Installing the Dock to start on boot (Linux with systemd): files in the user's own folder, a service that runs as that
// user, enabled for boot. The panel's install command ends here, and so does the terminal interface's "i".
import { execFileSync } from "node:child_process";
import { cpSync, existsSync, mkdirSync, realpathSync } from "node:fs";
import { homedir, userInfo } from "node:os";
import { join, resolve } from "node:path";

export const SERVICE_NAME = "ruthless-dock";
export const SERVICE_FILE = `/etc/systemd/system/${SERVICE_NAME}.service`;

/** Where an installed Dock lives. */
export const installDir = () => join(process.env.XDG_DATA_HOME || join(homedir(), ".local", "share"), "ruthless-dock");

export function unitFile(opts: { node: string; bundle: string; dir: string; user: string }): string {
  return `[Unit]
Description=Ruthless Dock
After=network-online.target
Wants=network-online.target

[Service]
User=${opts.user}
ExecStart="${opts.node}" "${opts.bundle}" --data "${opts.dir}" --no-tui
Restart=always
RestartSec=5
# Exit status 3 means the Server revoked this Dock; starting it again would not help.
RestartPreventExitStatus=3

[Install]
WantedBy=multi-user.target
`;
}

/** How commands are run, so tests can watch them. `input` is fed to the command's stdin. */
export type Exec = (cmd: string, args: string[], input?: string) => void;

const realExec: Exec = (cmd, args, input) => {
  // stdio is the terminal's, so sudo can ask for a password; only a unit file goes in on stdin.
  execFileSync(cmd, args, { input, stdio: [input === undefined ? "inherit" : "pipe", "inherit", "inherit"] });
};

export interface InstallOptions {
  /** The Dock's current data folder (config, adb key). */
  dataDir: string;
  /** The bundle that is running. */
  bundle: string;
  /** The folder to install into. Defaults to `installDir()`. */
  target?: string;
  say?: (text: string) => void;
  /** Runs once everything is in place and the service is enabled, just before it starts. A preview stops itself here so two Docks do not share one token. */
  beforeStart?: () => Promise<void> | void;
  exec?: Exec;
  platform?: NodeJS.Platform;
  isRoot?: boolean;
  user?: string;
  node?: string;
}

/** Throws with a message for the terminal when it cannot install here. */
export async function installService(o: InstallOptions): Promise<void> {
  const say = o.say ?? ((t: string) => console.log(t));
  const exec = o.exec ?? realExec;
  if ((o.platform ?? process.platform) !== "linux") throw new Error("Installing to start on boot is for Linux with systemd. Keep running the Dock from a terminal instead.");
  const root = o.isRoot ?? process.getuid?.() === 0;
  const sudo = root ? [] : ["sudo"];
  const run = (cmd: string, args: string[], input?: string) => exec(sudo[0] ?? cmd, sudo.length ? [cmd, ...args] : args, input);

  const dir = resolve(o.target ?? installDir());
  const same = (a: string, b: string) => { try { return realpathSync(a) === realpathSync(b); } catch { return resolve(a) === resolve(b); } };
  mkdirSync(dir, { recursive: true });
  const bundle = join(dir, "dock.mjs");
  if (!same(o.bundle, bundle)) {
    say(`Copying the Dock to ${dir} ...`);
    cpSync(o.bundle, bundle);
    // Its pairing and its adb key come with it, so the tablets stay allowed and the panel sees the same Dock.
    for (const name of ["dock.json", "adb-home", "acks.json"]) if (existsSync(join(o.dataDir, name)) && !same(o.dataDir, dir)) cpSync(join(o.dataDir, name), join(dir, name), { recursive: true });
  }

  say(`Writing ${SERVICE_FILE} (this may ask for your password) ...`);
  run("tee", [SERVICE_FILE], unitFile({ node: o.node ?? process.execPath, bundle, dir, user: o.user ?? userInfo().username }));
  run("systemctl", ["daemon-reload"]);
  run("systemctl", ["enable", SERVICE_NAME]);
  await o.beforeStart?.();
  run("systemctl", ["restart", SERVICE_NAME]);
  say("The Dock is installed and running as a service. It starts on boot.");
}
