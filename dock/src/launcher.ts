// The `dock` command: a small script on the PATH that runs this Dock with its own Node and its own files, so nobody types either.
import { chmodSync, existsSync, mkdirSync, readFileSync, rmSync, writeFileSync } from "node:fs";
import { homedir } from "node:os";
import { delimiter, join } from "node:path";

export const LAUNCHER_MARK = "# Ruthless Dock launcher";
/** The data folder the launcher was made for. The Dock reads it when no --data is given. */
export const DATA_ENV = "RUTHLESS_DOCK_DATA";
/** Where, in the data folder, the Dock remembers the launcher it made. */
const RECORD = "launcher";

const q = (s: string) => `'${s.replaceAll("'", `'\\''`)}'`;

export const launcherScript = (o: { node: string; bundle: string; dataDir: string }) => `#!/bin/sh
${LAUNCHER_MARK}. Written by the Dock and removed with it.
${DATA_ENV}=${q(o.dataDir)}
export ${DATA_ENV}
exec ${q(o.node)} ${q(o.bundle)} "$@"
`;

const isOurs = (path: string): boolean => {
  try {
    return readFileSync(path, "utf8").slice(0, 400).includes(LAUNCHER_MARK);
  } catch {
    return false;
  }
};

export interface LinkOptions {
  dataDir: string;
  /** The Node that runs the Dock. */
  node: string;
  /** The Dock bundle (dock.mjs). */
  bundle: string;
  env?: NodeJS.ProcessEnv;
  isRoot?: boolean;
  home?: string;
  say?: (text: string) => void;
}

export interface Linked {
  path: string;
  name: string;
  onPath: boolean;
}

/**
 * Makes the launcher, in `~/.local/bin` (`/usr/local/bin` as root). It is called `dock`, unless another command by that name is
 * already there: then `ruthless-dock`. Returns null, having said why, when there is no good name or place. Never throws.
 */
export function linkLauncher(o: LinkOptions): Linked | null {
  const say = o.say ?? ((t: string) => console.log(t));
  const env = o.env ?? process.env;
  const root = o.isRoot ?? process.getuid?.() === 0;
  const dir = root ? "/usr/local/bin" : join(o.home ?? homedir(), ".local", "bin");
  const pathDirs = (env.PATH ?? "").split(delimiter).filter(Boolean);
  const taken = (name: string) => [...pathDirs.map((d) => join(d, name)), join(dir, name)].some((p) => existsSync(p) && !isOurs(p));
  const name = ["dock", "ruthless-dock"].find((n) => !taken(n));
  if (!name) {
    say("Could not make a dock command: other commands called dock and ruthless-dock already exist.");
    return null;
  }
  const path = join(dir, name);
  try {
    mkdirSync(dir, { recursive: true });
    writeFileSync(path, launcherScript(o), { mode: 0o755 });
    chmodSync(path, 0o755);
    writeFileSync(join(o.dataDir, RECORD), path);
  } catch (e) {
    say(`Could not make the ${name} command in ${dir}: ${e instanceof Error ? e.message : e}`);
    return null;
  }
  const onPath = pathDirs.includes(dir);
  say(`You can now type ${name} from anywhere: ${name} help, ${name} status, ${name} logs.`);
  if (!onPath) {
    const shown = dir.startsWith(homedir()) ? dir.replace(homedir(), "$HOME") : dir;
    say(`${shown} is not on your PATH yet. To add it, run this once and log in again:\n  echo 'export PATH="${shown}:$PATH"' >> ~/.profile`);
  }
  return { path, name, onPath };
}

/** Takes away the launcher this data folder made, if it is still ours. */
export function unlinkLauncher(dataDir: string): void {
  try {
    const path = readFileSync(join(dataDir, RECORD), "utf8").trim();
    if (path && isOurs(path) && readFileSync(path, "utf8").includes(`${DATA_ENV}=${q(dataDir)}`)) rmSync(path, { force: true });
    rmSync(join(dataDir, RECORD), { force: true });
  } catch {
    // None was made.
  }
}
