// An in-memory adb for tests: tablets that answer the way real ones do.
import { AdbError, type Adb, type AdbDevice, type ShellResult } from "./types";

export interface FakeTablet {
  adbSerial: string;
  state: AdbDevice["state"];
  /** What the facts script prints (a fixture), for a tablet in the `device` state. */
  facts?: string;
  /** Answers to other shell commands, by the start of the command. */
  replies?: Record<string, string>;
  /** `settings put secure` and `settings get secure`, as the tablet keeps them. A value the tablet will not store goes in `refuse`. */
  secure?: Record<string, string>;
  refuse?: string[];
}

export class FakeAdb implements Adb {
  tablets: FakeTablet[] = [];
  /** Every shell command and install, in order. */
  calls: string[] = [];
  /** Makes `install` fail with this text. */
  installError?: string;

  async ensure() {
    return { version: "fake adb 1", source: "system" as const };
  }

  async devices(): Promise<AdbDevice[]> {
    return this.tablets.map((t) => ({ serial: t.adbSerial, state: t.state }));
  }

  async shell(serial: string, command: string): Promise<ShellResult> {
    this.calls.push(`shell ${serial} ${command}`);
    const t = this.tablets.find((x) => x.adbSerial === serial);
    if (!t) return { code: 1, out: "error: device not found" };
    if (command.startsWith("echo '##serial'")) return { code: 0, out: t.facts ?? "" };
    const put = /^settings put secure (\S+) '?([^']*)'?$/.exec(command);
    if (put) {
      if (!t.refuse?.includes(put[1])) (t.secure ??= {})[put[1]] = put[2];
      return { code: 0, out: "" };
    }
    const get = /^settings get secure (\S+)$/.exec(command);
    if (get) return { code: 0, out: `${t.secure?.[get[1]] ?? "null"}\n` };
    for (const [start, out] of Object.entries(t.replies ?? {})) if (command.startsWith(start)) return { code: 0, out };
    return { code: 0, out: "" };
  }

  async install(serial: string, apkPath: string): Promise<string> {
    this.calls.push(`install ${serial} ${apkPath}`);
    if (this.installError) throw new AdbError(this.installError);
    return "Success";
  }

  /** Makes `uninstall` fail with this text. */
  uninstallError?: string;

  async uninstall(serial: string, packageName: string): Promise<string> {
    this.calls.push(`uninstall ${serial} ${packageName}`);
    if (this.uninstallError) throw new AdbError(this.uninstallError);
    return "Success";
  }

  async stop() {}
}
