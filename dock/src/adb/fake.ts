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
  /** `settings put global` and `settings get global`, kept the same way. */
  global?: Record<string, string>;
  /** `cmd uimode night`: whether dark mode is on. A tablet starts with the display the Dock wants, so a test that is not about it sees no change. */
  night?: "yes" | "no";
  refuse?: string[];
  /** `getprop ro.product.manufacturer`; Samsung unless a test says otherwise. */
  maker?: string;
}

/** What a tablet answers for the display settings the Dock keeps (`DISPLAY_SETTINGS`) until a test says otherwise. */
const DISPLAY_SECURE: Record<string, string> = { navigation_mode: "2", edge_enable: "0" };
const DISPLAY_GLOBAL: Record<string, string> = { task_bar: "0" };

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
    if (get) return { code: 0, out: `${t.secure?.[get[1]] ?? DISPLAY_SECURE[get[1]] ?? "null"}\n` };
    const putGlobal = /^settings put global (\S+) '?([^']*)'?$/.exec(command);
    if (putGlobal) {
      if (!t.refuse?.includes(putGlobal[1])) (t.global ??= {})[putGlobal[1]] = putGlobal[2];
      return { code: 0, out: "" };
    }
    const getGlobal = /^settings get global (\S+)$/.exec(command);
    if (getGlobal) return { code: 0, out: `${t.global?.[getGlobal[1]] ?? DISPLAY_GLOBAL[getGlobal[1]] ?? "null"}\n` };
    if (command === "getprop ro.product.manufacturer") return { code: 0, out: `${t.maker ?? "samsung"}\n` };
    if (/^appops get \S+ GET_USAGE_STATS$/.test(command)) return { code: 0, out: `GET_USAGE_STATS: ${t.refuse?.includes("usage") ? "default" : "allow"}\n` };
    if (command === "cmd uimode night") return { code: 0, out: `Night mode: ${t.night ?? "yes"}\n` };
    const night = /^cmd uimode night (yes|no)$/.exec(command);
    if (night) {
      if (!t.refuse?.includes("night")) t.night = night[1] as "yes" | "no";
      return { code: 0, out: `Night mode: ${t.night ?? "yes"}\n` };
    }
    const nav = /^cmd overlay enable-exclusive --user 0 com\.android\.internal\.systemui\.navbar\.(gestural|threebutton)$/.exec(command);
    if (nav) {
      if (!t.refuse?.includes("navigation_mode")) (t.secure ??= {}).navigation_mode = nav[1] === "gestural" ? "2" : "0";
      return { code: 0, out: "Success\n" };
    }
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
