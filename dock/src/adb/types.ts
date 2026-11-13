export type AdbState = "device" | "unauthorized" | "offline";

export interface AdbDevice {
  /** What adb calls it: a USB serial, or `host:port` over wireless debugging. */
  serial: string;
  state: AdbState;
}

export interface ShellResult {
  /** The remote command's exit status, or -1 when it timed out. */
  code: number;
  out: string;
}

/**
 * The part of adb the Dock uses. The real one runs the `adb` binary (RealAdb); tests use a fake, and another
 * way of talking to adb can replace it without touching the rest.
 */
export interface Adb {
  /** Finds or downloads adb and starts the Dock's own adb server. Throws with a message fit for the terminal. */
  ensure(): Promise<{ version: string; source: "system" | "downloaded" }>;
  devices(): Promise<AdbDevice[]>;
  shell(serial: string, command: string, opts?: { timeoutMs?: number }): Promise<ShellResult>;
  /** `adb install -r`. Returns adb's output; throws when it does not say Success. */
  install(serial: string, apkPath: string): Promise<string>;
  /** `adb uninstall`: removes a package with no prompt. Throws unless adb says Success. */
  uninstall(serial: string, packageName: string): Promise<string>;
  /** Stops the Dock's own adb server. */
  stop(): Promise<void>;
}

export class AdbError extends Error {}
