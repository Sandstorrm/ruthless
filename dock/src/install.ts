// Installing the Dock to start on boot (Linux with systemd): files in the user's own folder, a service that runs as that
// user, enabled for boot. The panel's install command ends here, and so does the terminal interface's "i".
import { execFileSync } from "node:child_process";
import { cpSync, existsSync, mkdirSync, realpathSync } from "node:fs";
import { linkLauncher } from "./launcher";
import { homedir, userInfo } from "node:os";
import { basename, join, resolve, sep } from "node:path";

export const SERVICE_NAME = "ruthless-dock";
export const SERVICE_FILE = `/etc/systemd/system/${SERVICE_NAME}.service`;

/** Where the root-owned uninstaller goes, and the sudoers rule that lets the Dock's user run it (and only it, and only with `--service-only`) with no password. */
export const UNINSTALL_SCRIPT = "/usr/local/sbin/ruthless-dock-uninstall";
export const SUDOERS_FILE = `/etc/sudoers.d/${SERVICE_NAME}`;

/** The udev rule that lets the Dock's user open Android devices over USB, which most servers and NAS systems do not. */
export const UDEV_FILE = `/etc/udev/rules.d/51-${SERVICE_NAME}.rules`;

/** `ff4201` is the adb interface, so it covers every maker's device with USB debugging on, and nothing else. */
export const udevRule = (user: string) =>
  `# Written by \`dock install\`: lets the Ruthless Dock open devices that have USB debugging on.\nSUBSYSTEM=="usb", ENV{ID_USB_INTERFACES}=="*:ff4201:*", OWNER="${user}", MODE="0660"\n`;

/** What the Dock keeps in its data folder, by name. The uninstallers delete these and nothing else in the folder. */
export const DOCK_FILES = ["dock.json", "dock.json.tmp", "acks.json", "acks.json.tmp", "dock.log", "dock.mjs", "dock.mjs.bak", "dock.new.mjs", "status.json", "status.json.tmp", "launcher"];
export const DOCK_DIRS = ["adb-home", "apk", "platform-tools", "node", "node.download"];

/** For putting a value inside single quotes in `sh`. */
const q = (s: string) => `'${s.replaceAll("'", `'\\''`)}'`;

const resolveReal = (p: string) => { try { return realpathSync(p); } catch { return resolve(p); } };

/** Where an installed Dock lives. */
export const installDir = () => join(process.env.XDG_DATA_HOME || join(homedir(), ".local", "share"), "ruthless-dock");

/**
 * The uninstaller. Root owns it, so the Dock's user cannot change what it does. With `--service-only` (what the Dock runs
 * when the panel asks, allowed with no password by the sudoers rule) it only takes the service away: the Dock deletes its own
 * files and exits. Run by hand as root it also stops the Dock and deletes its files, for a Dock the panel cannot reach.
 */
export function uninstallScript(dir: string, launcher?: string): string {
  return `#!/bin/sh
# Removes the Ruthless Dock from this computer. Written by \`dock install\`; only root can change it.
#   sudo ruthless-dock-uninstall                  removes the service and the Dock's files
#   sudo ruthless-dock-uninstall --service-only   removes the service only (the Dock runs this when the panel removes it)
set -u
DIR=${q(dir)}
[ "$(id -u)" -eq 0 ] || { echo "Run this as root: sudo $0" >&2; exit 1; }
systemctl disable ${SERVICE_NAME} >/dev/null 2>&1 || true
rm -f ${q(SERVICE_FILE)} ${q(SUDOERS_FILE)}
rm -f ${q(UDEV_FILE)}
systemctl daemon-reload || true
udevadm control --reload-rules >/dev/null 2>&1 || true
if [ "\${1:-}" = "--service-only" ]; then
  rm -f "$0"
  exit 0
fi
systemctl stop ${SERVICE_NAME} >/dev/null 2>&1 || true
${launcher ? `# The dock command, if it is still the Dock's own.
LAUNCHER=${q(launcher)}
if [ -f "$LAUNCHER" ] && [ ! -L "$LAUNCHER" ] && head -c 400 "$LAUNCHER" | grep -q '# Ruthless Dock launcher'; then rm -f "$LAUNCHER"; fi
` : ""}if [ -d "$DIR" ] && [ ! -L "$DIR" ]; then
  for f in ${DOCK_FILES.join(" ")}; do rm -f "$DIR/$f"; done
  for d in ${DOCK_DIRS.join(" ")}; do rm -rf "$DIR/$d"; done
  rmdir "$DIR" 2>/dev/null || echo "Left $DIR: other files are in it."
fi
rm -f "$0"
echo "The Ruthless Dock is removed from this computer. If the panel still lists it, remove it there too (Settings > Docks)."
`;
}

export const sudoersFile = (user: string) => `${user} ALL=(root) NOPASSWD: ${UNINSTALL_SCRIPT} --service-only\n`;

export function unitFile(opts: { node: string; bundle: string; dir: string; user: string }): string {
  return `[Unit]
Description=Ruthless Dock
After=network-online.target
Wants=network-online.target

[Service]
User=${opts.user}
ExecStart="${opts.node}" "${opts.bundle}" run --data "${opts.dir}" --no-tui
Environment=RUTHLESS_DOCK_SERVICE=1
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
  execFileSync(cmd, args, { input, stdio: [input === undefined ? "inherit" : "pipe", input === undefined ? "inherit" : "ignore", "inherit"] });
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
  /** Makes the dock command. Tests replace it so they do not write into the real home folder. */
  link?: typeof linkLauncher;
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

  // A Node the Dock downloaded for itself sits in its data folder; the service needs its own copy next to the copied Dock.
  let node = o.node ?? process.execPath;
  const ownNode = join(o.dataDir, "node");
  if (existsSync(ownNode) && !same(o.dataDir, dir) && resolveReal(node).startsWith(resolveReal(ownNode) + sep)) {
    say(`Copying the Dock's Node to ${dir} ...`);
    cpSync(ownNode, join(dir, "node"), { recursive: true });
    node = join(dir, "node", resolveReal(node).slice(resolveReal(ownNode).length + 1));
  }
  // The run and install scripts already made it for this folder (and said so); a Dock moving here from a preview says it.
  const linked = (o.link ?? linkLauncher)({ dataDir: dir, node, bundle, say: same(o.dataDir, dir) ? () => {} : say, isRoot: o.isRoot });

  say(`Writing ${SERVICE_FILE} (this may ask for your password) ...`);
  run("tee", [SERVICE_FILE], unitFile({ node, bundle, dir, user: o.user ?? userInfo().username }));
  // The way out: a root-owned uninstaller, and permission for this user to run it with --service-only and nothing else.
  say(`Writing ${UNINSTALL_SCRIPT} and ${SUDOERS_FILE} ...`);
  run("tee", [UNINSTALL_SCRIPT], uninstallScript(dir, linked?.path));
  run("chmod", ["0755", UNINSTALL_SCRIPT]);
  const staged = `${SUDOERS_FILE}.new`; // sudo ignores a file with a dot in its name until it has been checked and renamed.
  run("tee", [staged], sudoersFile(o.user ?? userInfo().username));
  run("chmod", ["0440", staged]);
  run("visudo", ["-cf", staged]);
  run("mv", [staged, SUDOERS_FILE]);
  // adb can only use a device its user may open. Not worth failing the install over: the Dock says so per device.
  say(`Writing ${UDEV_FILE}, so the Dock may use devices over USB ...`);
  try {
    run("tee", [UDEV_FILE], udevRule(o.user ?? userInfo().username));
    run("udevadm", ["control", "--reload-rules"]);
    run("udevadm", ["trigger", "--subsystem-match=usb"]);
    run("udevadm", ["settle", "--timeout=10"]);
  } catch {
    say("Could not set up USB access. If a plugged-in device does not show up, this computer is not letting the Dock open it.");
  }
  run("systemctl", ["daemon-reload"]);
  run("systemctl", ["enable", SERVICE_NAME]);
  await o.beforeStart?.();
  run("systemctl", ["restart", SERVICE_NAME]);
  say("The Dock is installed and running as a service. It starts on boot.");
  say(`To remove it later: Remove in the panel's Settings > Docks, or on this computer: sudo ${basename(UNINSTALL_SCRIPT)}`);
}
