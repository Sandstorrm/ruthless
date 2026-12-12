// What the installed service is doing, and how to start and stop it.
import { execFileSync } from "node:child_process";
import { existsSync } from "node:fs";
import { SERVICE_FILE, SERVICE_NAME } from "./install";

export type ServiceState = "running" | "stopped" | "not installed" | "unavailable";

export interface SystemdOptions {
  platform?: NodeJS.Platform;
  fileExists?: (path: string) => boolean;
  /** Runs a command and returns its exit status (0 for success). */
  run?: (cmd: string, args: string[]) => number;
}

const realRun = (cmd: string, args: string[]): number => {
  try {
    execFileSync(cmd, args, { stdio: "ignore", timeout: 10_000 });
    return 0;
  } catch (e) {
    return typeof (e as { status?: unknown }).status === "number" ? (e as { status: number }).status : 127;
  }
};

export function serviceState(o: SystemdOptions = {}): ServiceState {
  if ((o.platform ?? process.platform) !== "linux") return "unavailable";
  if (!(o.fileExists ?? existsSync)(SERVICE_FILE)) return "not installed";
  return (o.run ?? realRun)("systemctl", ["is-active", "--quiet", SERVICE_NAME]) === 0 ? "running" : "stopped";
}

/** `sudo systemctl <action> ruthless-dock`, with the terminal's own input and output so sudo can ask for a password. */
export function controlService(action: "start" | "stop" | "restart", o: { isRoot?: boolean; exec?: (cmd: string, args: string[]) => void } = {}): void {
  const root = o.isRoot ?? process.getuid?.() === 0;
  const exec = o.exec ?? ((cmd, args) => void execFileSync(cmd, args, { stdio: "inherit" }));
  if (root) exec("systemctl", [action, SERVICE_NAME]);
  else exec("sudo", ["systemctl", action, SERVICE_NAME]);
}
