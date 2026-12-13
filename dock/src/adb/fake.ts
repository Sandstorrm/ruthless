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
  /** The maker's allow list for background apps, with its screen. Left out: the device has none, as a Samsung. */
  background?: FakeBackground;
}

/** A maker that stops apps in the background (Allwinner's "awbms"), as the KB1008 does it. */
export interface FakeBackground {
  /** The apps on the maker's screen, in its order: what each is called and its package. */
  apps: [label: string, packageName: string][];
  /** The packages allowed. The screen saves its switches a second after the last tap, open or not. */
  allowed: string[];
  /** Behind a PIN. */
  locked?: boolean;
  /** Switches that do not stay on. */
  stuck?: boolean;
  /** How many dumps of the screen come back empty before it is drawn. */
  blank?: number;
  /** How many taps a notification's banner takes, opening its app over the screen. */
  banner?: number;
  /** Half seconds left until the switches are saved. */
  saveIn?: number;
  /** How far the screen is scrolled, in rows; null while it is not open. */
  at?: number | null;
  /** The switches as they are on the open screen. */
  on?: Set<string>;
}

const ROWS = 3;

/** The maker's screen, `dumpsys` and the taps on it; undefined for any other command. */
function makerScreen(b: FakeBackground, command: string): string | undefined {
  if (command === "dumpsys background whitelist") return `System Whitelist:\n....[android, com.google]\nUser Whitelist:\n....[${b.allowed.join(", ")}]\n`;
  if (command === "dumpsys trust") return `User "Owner" (current): trustState=UNTRUSTED, deviceLocked=${b.locked ? 1 : 0}`;
  if (command === "am start -W -n com.softwinner.awmanager/.AwManager") {
    b.at = 0;
    b.on = new Set(b.allowed);
    return "Status: ok";
  }
  const sleep = /^sleep ([\d.]+)$/.exec(command);
  if (sleep) {
    if (b.saveIn && (b.saveIn -= Math.min(b.saveIn, Number(sleep[1]) * 2)) === 0) b.allowed = [...b.on!];
    return "";
  }
  if (b.at == null) return undefined;
  if (command.startsWith("uiautomator dump")) {
    if (b.blank && b.blank-- > 0) return "<hierarchy></hierarchy>";
    const rows = b.apps.slice(b.at, b.at + ROWS).map(([label, pkg], i) => {
      const y = 150 + i * 80;
      return `<node text="${label}" resource-id="android:id/title" bounds="[100,${y}][200,${y + 20}]" /><node text="" resource-id="com.softwinner.awmanager:id/switchWidget" checked="${b.on!.has(pkg)}" bounds="[1190,${y}][1236,${y + 22}]" />`;
    });
    return `<hierarchy><node text="" resource-id="com.softwinner.awmanager:id/app_list" bounds="[20,150][1260,768]">${rows.join("")}</node></hierarchy>`;
  }
  const tap = /^input tap \d+ (\d+)$/.exec(command);
  if (tap && b.banner) {
    b.banner--;
    b.at = null;
    return "";
  }
  if (tap) {
    const pkg = b.apps[b.at + Math.floor((Number(tap[1]) - 150) / 80)]?.[1];
    if (pkg && !b.on!.delete(pkg) && !b.stuck) b.on!.add(pkg);
    b.saveIn = 2;
    return "";
  }
  if (command.startsWith("input swipe")) {
    b.at = Math.min(b.at + ROWS - 1, Math.max(b.apps.length - ROWS, 0));
    return "";
  }
  if (command === "input keyevent KEYCODE_HOME") {
    b.at = null;
    return "";
  }
  return undefined;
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
    const screen = t.background && makerScreen(t.background, command);
    if (screen !== undefined) return { code: 0, out: screen };
    const put = /^settings put secure (\S+) '?([^']*)'?$/.exec(command);
    if (put) {
      if (!t.refuse?.includes(put[1])) (t.secure ??= {})[put[1]] = put[2];
      return { code: 0, out: "" };
    }
    const drop = /^settings delete secure (\S+)$/.exec(command);
    if (drop) {
      delete t.secure?.[drop[1]];
      return { code: 0, out: "Deleted 1 rows\n" };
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
