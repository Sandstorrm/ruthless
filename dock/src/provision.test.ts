import { createHash } from "node:crypto";
import { readFileSync, mkdtempSync, rmSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { FakeAdb } from "./adb/fake";
import type { SetupTabletParams } from "./api";
import { fetchApk, installGuard, pairTablet, q, rotateToken, setupTablet, SetupFailed, tuneGuard, typeChunks, typeEmail, typePassword, uninstallGuard, updateGuard, type ProvisionDeps } from "./provision";
import { TabletScanner } from "./tablets";

const fixture = (name: string) => readFileSync(new URL(`./adb/fixtures/${name}`, import.meta.url), "utf8");
const APK = Buffer.from("pretend this is an apk");
/** What `cmd deviceidle whitelist` prints once the Guard is on the Doze whitelist. */
const WHITELISTED = "system-excidle,com.android.shell,2000\nuser,me.sandstorm.ruthless.guard,10123";
const SERVICE = "me.sandstorm.ruthless.guard/me.sandstorm.ruthless.guard.ScreenshotService";
const sha = (b: Buffer) => createHash("sha256").update(b).digest("hex");

let dir: string;
let adb: FakeAdb;
let deps: ProvisionDeps;
let downloads: number;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), "dock-prov-"));
  adb = new FakeAdb();
  downloads = 0;
  deps = {
    adb, scanner: new TabletScanner(adb), dataDir: dir, sleep: async () => {},
    fetchFile: (async () => { downloads++; return new Response(APK); }) as typeof fetch,
  };
});
afterEach(() => rmSync(dir, { recursive: true, force: true }));

const params = (over: Partial<SetupTabletParams> = {}): SetupTabletParams => ({
  serial: "RZ2Y700FRESH", serverUrl: "http://s:3010", apkUrl: "http://s:3010/v1/guard.apk", apkSha256: sha(APK), pairingToken: "tok-en_123", deviceName: "Ada tablet", ...over,
});
/** A fresh tablet with its accounts gone, which is what setup starts from. */
const cleanTablet = (replies: Record<string, string> = {}) => adb.tablets.push({
  adbSerial: "usb-1", state: "device", facts: fixture("fresh-tablet.txt").replace("  Accounts: 1\n    Account {name=someone@example.com, type=com.google}\n", "  Accounts: 0\n"),
  replies: { "dpm set-device-owner": "Success: Device owner set to package ComponentInfo{me.sandstorm.ruthless.guard/me.sandstorm.ruthless.guard.GuardAdminReceiver}", "am broadcast": 'Broadcast completed: result=0, data="OK: paired as device dev-1"', "cmd deviceidle whitelist": WHITELISTED, ...replies },
});
const commands = () => adb.calls.map((c) => c.replace(/^shell usb-1 /, ""));

describe("setupTablet", () => {
  it("installs the Guard, makes it Device Owner, grants usage access and pairs it", async () => {
    cleanTablet();
    expect(await setupTablet(deps, params())).toBe("OK: paired as device dev-1");
    const c = commands().filter((x) => !x.includes("##serial"));
    expect(c[0]).toMatch(/^install usb-1 .*ruthless-guard-.*\.apk$/);
    expect(c[1]).toBe("dpm set-device-owner me.sandstorm.ruthless.guard/.GuardAdminReceiver");
    expect(c[2]).toBe("appops set me.sandstorm.ruthless.guard GET_USAGE_STATS allow");
    expect(c[3]).toBe("appops get me.sandstorm.ruthless.guard GET_USAGE_STATS");
    expect(c.slice(4, 8)).toEqual([
      "cmd deviceidle whitelist +me.sandstorm.ruthless.guard",
      "appops set me.sandstorm.ruthless.guard RUN_ANY_IN_BACKGROUND allow",
      "appops set me.sandstorm.ruthless.guard RUN_IN_BACKGROUND allow",
      "cmd deviceidle whitelist",
    ]);
    expect(c.slice(8, 13)).toEqual([
      "pm grant me.sandstorm.ruthless.guard android.permission.WRITE_SECURE_SETTINGS",
      "settings get secure enabled_accessibility_services",
      `settings put secure enabled_accessibility_services '${SERVICE}'`,
      "settings put secure accessibility_enabled 1",
      "settings get secure enabled_accessibility_services",
    ]);
    expect(c[13]).toBe("am broadcast -n me.sandstorm.ruthless.guard/.ProvisionReceiver -a me.sandstorm.ruthless.guard.PROVISION --es server 'http://s:3010' --es token 'tok-en_123'");
  });

  it("carries on, and says so, when the tablet does not put the Guard on the Doze whitelist", async () => {
    cleanTablet({ "cmd deviceidle whitelist": "system-excidle,com.android.shell,2000" });
    expect(await setupTablet(deps, params())).toBe("OK: paired as device dev-1 The Guard is not on the device's battery whitelist; add it under battery settings.");
  });

  it("stops before touching a tablet that has accounts", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("fresh-tablet.txt") });
    await expect(setupTablet(deps, params())).rejects.toThrow(/1 account signed in/);
    expect(commands().some((c) => c.startsWith("install"))).toBe(false);
    expect(downloads).toBe(0);
  });

  it("stops for a tablet that already has the Guard, another Device Owner, no permission, or that is gone", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt") });
    await expect(setupTablet(deps, params({ serial: "RZ2Y700TEST" }))).rejects.toThrow(/already Device Owner/);
    adb.tablets[0].facts = fixture("tablet-with-guard.txt").replace("me.sandstorm.ruthless.guard/me.sandstorm.ruthless.guard.GuardAdminReceiver", "com.other/com.other.Admin");
    await expect(setupTablet(deps, params({ serial: "RZ2Y700TEST" }))).rejects.toThrow(/Another app is already Device Owner/);
    adb.tablets[0].state = "unauthorized";
    await expect(setupTablet(deps, params({ serial: "usb-1" }))).rejects.toThrow(/allow USB debugging/);
    adb.tablets.length = 0;
    await expect(setupTablet(deps, params())).rejects.toThrow(/not attached/);
  });

  it("says when the tablet is plugged in but USB debugging is off", async () => {
    deps.scanner = new TabletScanner(adb, Date.now, () => {}, async () => [{ serial: "NODEBUG", adb: false }, { serial: "HELD", adb: true }]);
    await expect(setupTablet(deps, params({ serial: "NODEBUG" }))).rejects.toThrow(/USB debugging is off/);
    await expect(setupTablet(deps, params({ serial: "HELD" }))).rejects.toThrow(/adb kill-server/);
  });

  it("says why Android refused Device Owner", async () => {
    cleanTablet({ "dpm set-device-owner": "java.lang.IllegalStateException: Not allowed to set the device owner because there are already some accounts on the device" });
    await expect(setupTablet(deps, params())).rejects.toThrow(/already some accounts/);
  });

  it("says when the install failed, and when the Guard did not pair", async () => {
    cleanTablet();
    adb.installError = "Failure [INSTALL_FAILED_VERSION_DOWNGRADE]";
    await expect(setupTablet(deps, params())).rejects.toThrow(/VERSION_DOWNGRADE/);
    adb.installError = undefined;
    adb.tablets[0].replies!["am broadcast"] = 'Broadcast completed: result=0, data="FAILED: Pairing failed: 401"';
    await expect(setupTablet(deps, params())).rejects.toThrow(/did not pair: FAILED: Pairing failed: 401/);
    adb.tablets[0].replies!["am broadcast"] = "Broadcast completed: result=0";
    await expect(setupTablet(deps, params())).rejects.toThrow(/no answer|Broadcast completed/);
  });

  it("shows progress on the tablet while it works, and clears it after", async () => {
    cleanTablet();
    const seen: (string | undefined)[] = [];
    const orig = adb.install.bind(adb);
    adb.install = async (s, a) => { seen.push(deps.scanner.find("RZ2Y700FRESH")?.busy); return orig(s, a); };
    await setupTablet(deps, params());
    expect(seen).toEqual(["Installing the Guard"]);
    expect(deps.scanner.find("RZ2Y700FRESH")?.busy).toBeUndefined();
  });

  it("clears the progress even when the setup fails", async () => {
    cleanTablet({ "dpm set-device-owner": "Error: nope" });
    await expect(setupTablet(deps, params())).rejects.toBeInstanceOf(SetupFailed);
    expect(deps.scanner.find("RZ2Y700FRESH")?.busy).toBeUndefined();
  });
});

describe("fetchApk", () => {
  it("downloads once and reuses the copy while the checksum matches", async () => {
    const a = await fetchApk(deps, "http://s/apk", sha(APK));
    const b = await fetchApk(deps, "http://s/apk", sha(APK));
    expect(a).toBe(b);
    expect(downloads).toBe(1);
    expect(readFileSync(a)).toEqual(APK);
  });

  it("refuses a download that is not what the Server said, and keeps nothing", async () => {
    await expect(fetchApk(deps, "http://s/apk", "0".repeat(64))).rejects.toThrow(/checksum/);
    expect(() => readFileSync(join(dir, "apk", `ruthless-guard-${"0".repeat(12)}.apk`))).toThrow();
    expect(() => readFileSync(join(dir, "apk", `ruthless-guard-${"0".repeat(12)}.apk.part`))).toThrow();
  });

  it("explains a failed download", async () => {
    deps.fetchFile = (async () => new Response("no", { status: 404 })) as typeof fetch;
    await expect(fetchApk(deps, "http://s/apk", sha(APK))).rejects.toThrow(/404/);
  });
});

describe("quoting for the tablet's shell", () => {
  it("keeps odd characters inside one word", () => {
    expect(q("a b'c")).toBe(`'a b'\\''c'`);
  });
});

describe("installGuard and pairTablet", () => {
  it("installs without pairing", async () => {
    cleanTablet();
    expect(await installGuard(deps, { serial: "RZ2Y700FRESH", apkUrl: "http://s/apk", apkSha256: sha(APK) })).toBe("Guard installed and Device Owner.");
    const c = commands().filter((x) => !x.includes("##serial"));
    expect(c.map((x) => x.split(" ")[0])).toEqual(["install", "dpm", "appops", "appops", "cmd", "appops", "appops", "cmd", "pm", "settings", "settings", "settings", "settings"]);
  });

  it("lets the Guard run before pairing it or changing its token, so its signal to reconnect is not swallowed", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"), replies: { "am broadcast": 'Broadcast completed: result=0, data="OK: paired as device d9"', "cmd deviceidle whitelist": WHITELISTED } });
    let sentBefore: boolean[] = [];
    deps.keeper = { run: async () => { sentBefore.push(commands().some((c) => c.startsWith("am broadcast"))); return { notice: null, locked: false }; } };
    await pairTablet(deps, { serial: "RZ2Y700TEST", serverUrl: "http://s:3010", pairingToken: "tok" });
    expect(sentBefore).toEqual([false]);
    adb.calls.length = 0;
    sentBefore = [];
    await rotateToken(deps, { serial: "RZ2Y700TEST", serverUrl: "http://s:3010", deviceToken: "tok2" });
    expect(sentBefore).toEqual([false]);
  });

  it("pairs a tablet that has the Guard, replacing an old pairing when asked", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"), replies: { "am broadcast": 'Broadcast completed: result=0, data="OK: paired as device d9"', "cmd deviceidle whitelist": WHITELISTED } });
    const p = { serial: "RZ2Y700TEST", serverUrl: "http://s:3010", pairingToken: "tok" };
    expect(await pairTablet(deps, { ...p, force: true })).toBe("OK: paired as device d9");
    expect(commands().find((c) => c.startsWith("am broadcast"))).toContain("--ez force true");
    await pairTablet(deps, p);
    expect(commands().filter((c) => c.startsWith("am broadcast")).pop()).not.toContain("force");
  });

  it("will not pair a tablet that does not have the Guard as Device Owner", async () => {
    cleanTablet();
    await expect(pairTablet(deps, { serial: "RZ2Y700FRESH", serverUrl: "http://s", pairingToken: "t" })).rejects.toThrow(/not Device Owner/);
    expect(commands().some((c) => c.startsWith("am broadcast"))).toBe(false);
  });
});

describe("pairTablet battery exemption", () => {
  it("also exempts a Guard that was set up by hand", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"), replies: { "am broadcast": 'Broadcast completed: result=0, data="OK: paired as device d9"', "cmd deviceidle whitelist": WHITELISTED } });
    await pairTablet(deps, { serial: "RZ2Y700TEST", serverUrl: "http://s:3010", pairingToken: "tok" });
    expect(commands()).toContain("cmd deviceidle whitelist +me.sandstorm.ruthless.guard");
  });
});

describe("allowing screenshots", () => {
  const guardTablet = (over: Partial<Parameters<typeof adb.tablets.push>[0]> = {}) => adb.tablets.push({
    adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"),
    replies: { "am broadcast": 'Broadcast completed: result=0, data="OK: paired as device d9"', "cmd deviceidle whitelist": WHITELISTED }, ...over,
  });
  const pairParams = { serial: "RZ2Y700TEST", serverUrl: "http://s:3010", pairingToken: "tok" };

  it("grants the permission and adds the service to the ones already enabled, keeping them", async () => {
    guardTablet({ secure: { enabled_accessibility_services: "com.other/.Svc" } });
    expect(await pairTablet(deps, pairParams)).toBe("OK: paired as device d9");
    expect(adb.tablets[0].secure).toEqual({ enabled_accessibility_services: `com.other/.Svc:${SERVICE}`, accessibility_enabled: "1" });
    expect(commands()).toContain("pm grant me.sandstorm.ruthless.guard android.permission.WRITE_SECURE_SETTINGS");
  });

  it("leaves a tablet that already has it on alone, apart from the grant", async () => {
    guardTablet({ secure: { enabled_accessibility_services: SERVICE } });
    await pairTablet(deps, pairParams);
    expect(commands().filter((c) => c.startsWith("settings put"))).toEqual([]);
  });

  it("says so when the tablet will not turn it on", async () => {
    guardTablet({ refuse: ["enabled_accessibility_services"] });
    expect(await pairTablet(deps, pairParams)).toBe("OK: paired as device d9 Screenshots are not switched on; turn on the Guard under Accessibility in the device's settings.");
  });

  it("is done in the nightly rotation too, without changing the Guard's answer", async () => {
    guardTablet({ replies: { "am broadcast": 'Broadcast completed: result=0, data="OK: token rotated"' } });
    expect(await rotateToken(deps, { serial: "RZ2Y700TEST", serverUrl: "http://s", deviceToken: "t" })).toBe("OK: token rotated");
    expect(adb.tablets[0].secure?.enabled_accessibility_services).toBe(SERVICE);
  });
});

describe("keeping the display", () => {
  const guardTablet = (over: Partial<Parameters<typeof adb.tablets.push>[0]> = {}) => adb.tablets.push({
    adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"),
    replies: { "am broadcast": 'Broadcast completed: result=0, data="OK: token rotated"' }, ...over,
  });
  const rotate = () => rotateToken(deps, { serial: "RZ2Y700TEST", serverUrl: "http://s", deviceToken: "t" });
  const changes = () => commands().filter((c) => /^(cmd uimode night (yes|no)|cmd overlay|settings put (global|secure) (task_bar|edge_enable))/.test(c));

  it("changes nothing on a tablet that already has dark mode, swipe gestures, no edge panels and no taskbar", async () => {
    guardTablet();
    expect(await rotate()).toBe("OK: token rotated");
    expect(changes()).toEqual([]);
  });

  it("sets what is wrong, and only that", async () => {
    guardTablet({ night: "no", secure: { navigation_mode: "0", edge_enable: "1" }, global: { task_bar: "1" } });
    expect(await rotate()).toBe("OK: token rotated");
    expect(changes()).toEqual([
      "cmd uimode night yes",
      "cmd overlay enable-exclusive --user 0 com.android.internal.systemui.navbar.gestural",
      "settings put secure edge_enable 0",
      "settings put global task_bar 0",
    ]);
    expect(adb.tablets[0].night).toBe("yes");
    expect(adb.tablets[0].secure).toMatchObject({ navigation_mode: "2", edge_enable: "0" });
    expect(adb.tablets[0].global).toEqual({ task_bar: "0" });
  });

  it("leaves the Guard's answer alone when the tablet will not take a setting", async () => {
    guardTablet({ global: { task_bar: "1" }, refuse: ["task_bar"] });
    expect(await rotate()).toBe("OK: token rotated");
  });

  it("is done when a tablet is paired and when the Guard is updated, and says what it could not set", async () => {
    guardTablet({ night: "no", refuse: ["night"], replies: { "am broadcast": 'Broadcast completed: result=0, data="OK: paired as device d9"', "cmd deviceidle whitelist": WHITELISTED } });
    expect(await pairTablet(deps, { serial: "RZ2Y700TEST", serverUrl: "http://s:3010", pairingToken: "tok" })).toBe("OK: paired as device d9 The device would not set: dark mode.");
    adb.calls.length = 0;
    adb.tablets[0].night = "no";
    expect(await updateGuard(deps, { serial: "RZ2Y700TEST", version: 99, apkUrl: "http://s:3010/v1/guard.apk", apkSha256: sha(APK) })).toBe("Guard updated to version 99. The device would not set: dark mode.");
  });

  it("is done at the end of a full setup", async () => {
    cleanTablet();
    adb.tablets[0].night = "no";
    expect(await setupTablet(deps, params())).toBe("OK: paired as device dev-1");
    const c = commands().filter((x) => !x.includes("##serial"));
    expect(c.slice(c.indexOf("cmd uimode night"))).toEqual(["cmd uimode night", "cmd uimode night yes", "cmd uimode night", "settings get secure navigation_mode", "settings get secure edge_enable", "settings get global task_bar"]);
    expect(adb.tablets[0].night).toBe("yes");
  });
});

describe("tuneGuard", () => {
  it("grants usage access, the battery exemption and screenshots to a device whose Guard is Device Owner", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"), replies: { "cmd deviceidle whitelist": WHITELISTED } });
    expect(await tuneGuard(deps, { serial: "RZ2Y700TEST" })).toBe("The Guard has what it needs.");
    const c = commands();
    expect(c).toContain("appops set me.sandstorm.ruthless.guard GET_USAGE_STATS allow");
    expect(c).toContain("cmd deviceidle whitelist +me.sandstorm.ruthless.guard");
    expect(c).toContain("pm grant me.sandstorm.ruthless.guard android.permission.WRITE_SECURE_SETTINGS");
    expect(c.some((x) => x.startsWith("am broadcast"))).toBe(false); // Its pairing is left alone.
  });

  it("refuses a device where the Guard is not Device Owner", async () => {
    cleanTablet();
    await expect(tuneGuard(deps, { serial: "RZ2Y700FRESH" })).rejects.toThrow(/not Device Owner/);
  });
});

describe("what a device will not take", () => {
  const device = (over: Partial<Parameters<typeof adb.tablets.push>[0]> = {}) => adb.tablets.push({
    adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"), replies: { "cmd deviceidle whitelist": WHITELISTED }, ...over,
  });
  const tune = async () => {
    const problems: string[] = [];
    await tuneGuard({ ...deps, problems }, { serial: "RZ2Y700TEST" });
    return problems;
  };

  it("is kept apart from the result, usage access included", async () => {
    device({ night: "no", refuse: ["night", "usage"] });
    expect(await tune()).toEqual(["Usage access is not granted, so time limits and usage history will not work.", "The device would not set: dark mode."]);
  });

  it("is nothing when everything takes", async () => {
    device({ night: "no", secure: { navigation_mode: "0" } });
    expect(await tune()).toEqual([]);
  });

  it("leaves the Samsung settings alone on another maker's device, and says nothing about them", async () => {
    device({ maker: "Google", secure: { navigation_mode: "2", edge_enable: "null" }, global: { task_bar: "null" }, refuse: ["edge_enable", "task_bar"] });
    expect(await tune()).toEqual([]);
    expect(commands().filter((c) => /^settings put (secure edge_enable|global task_bar)/.test(c))).toEqual([]);
  });

  it("says so when a Samsung will not take them", async () => {
    device({ global: { task_bar: "1" }, refuse: ["task_bar"] });
    expect(await tune()).toEqual(["The device would not set: taskbar off."]);
  });
});

describe("typeChunks", () => {
  it("writes a space as %s and types a % on its own, so a % before an s cannot become a space", () => {
    expect(typeChunks("abc")).toEqual(["abc"]);
    expect(typeChunks("a b")).toEqual(["a%sb"]);
    expect(typeChunks("50%sale")).toEqual(["50", "%", "sale"]);
    expect(typeChunks("%%")).toEqual(["%", "%"]);
  });

  it("keeps each call short and loses nothing", () => {
    const password = "Aa1!".repeat(20);
    const chunks = typeChunks(password);
    expect(chunks.length).toBeGreaterThan(1);
    expect(chunks.every((c) => c.length <= 16)).toBe(true);
    expect(chunks.join("")).toBe(password);
  });
});

describe("typeEmail", () => {
  it("types the email into the focused field with input text, as the password is typed, and says so", async () => {
    cleanTablet();
    expect(await typeEmail(deps, { serial: "RZ2Y700FRESH", email: "ada@example.com" })).toBe("Email typed.");
    expect(commands().filter((c) => c.startsWith("input text"))).toEqual(["input text 'ada@example.com'"]);
  });

  it("types a long email in short pieces and loses nothing", async () => {
    cleanTablet();
    const email = `${"a".repeat(40)}@example.com`;
    await typeEmail(deps, { serial: "RZ2Y700FRESH", email });
    const typed = commands().filter((c) => c.startsWith("input text")).map((c) => c.slice("input text ".length).replaceAll("'", ""));
    expect(typed.length).toBeGreaterThan(1);
    expect(typed.join("")).toBe(email);
  });
});

describe("typePassword", () => {
  const typed = () => commands().filter((c) => c.startsWith("input text")).map((c) => c.slice("input text ".length));

  it("types the password into the focused field with input text, quoted for the tablet's shell", async () => {
    cleanTablet();
    expect(await typePassword(deps, { serial: "RZ2Y700FRESH", password: "it's a $ecret & 100%sure" })).toBe("Password typed.");
    expect(typed()).toEqual([`'it'\\''s%sa%s$ecret%s'`, `'&%s100'`, `'%'`, `'sure'`]);
    // What the tablet's shell and `input text` make of each call, one at a time, is the password again.
    const decoded = typed().map((c) => c.replaceAll("'\\''", "\u0000").replaceAll("'", "").replaceAll("\u0000", "'").replaceAll("%s", " ")).join("");
    expect(decoded).toBe("it's a $ecret & 100%sure");
  });

  it("does not put the password in the log or the progress", async () => {
    cleanTablet();
    const seen: (string | undefined)[] = [];
    const orig = adb.shell.bind(adb);
    adb.shell = async (s, c) => { seen.push(deps.scanner.find("RZ2Y700FRESH")?.busy); return orig(s, c); };
    await typePassword(deps, { serial: "RZ2Y700FRESH", password: "hunter2" });
    expect(seen.some((b) => b?.includes("hunter2"))).toBe(false);
  });

  it("says so when the tablet would not take the typing, without repeating the password", async () => {
    cleanTablet();
    const orig = adb.shell.bind(adb);
    adb.shell = async (s, c) => c.startsWith("input text") ? { code: 1, out: "Exception occurred while executing 'text'" } : orig(s, c);
    const err = await typePassword(deps, { serial: "RZ2Y700FRESH", password: "hunter2" }).catch((e: Error) => e);
    expect(err).toBeInstanceOf(SetupFailed);
    expect((err as Error).message).not.toContain("hunter2");
  });

  it("refuses a tablet that is not answering", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "unauthorized", facts: "" });
    await expect(typePassword(deps, { serial: "usb-1", password: "x" })).rejects.toThrow(/allow USB debugging/);
    expect(commands().some((c) => c.startsWith("input text"))).toBe(false);
  });
});

describe("rotateToken", () => {
  const p = { serial: "RZ2Y700TEST", serverUrl: "http://192.168.1.10:3010", deviceToken: "new-tok_1" };

  it("gives the Guard the new token and address, and returns its answer", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"), replies: { "am broadcast": 'Broadcast completed: result=0, data="OK: token rotated"' } });
    expect(await rotateToken(deps, p)).toBe("OK: token rotated");
    expect(commands().find((c) => c.startsWith("am broadcast"))).toBe(
      "am broadcast -n me.sandstorm.ruthless.guard/.ProvisionReceiver -a me.sandstorm.ruthless.guard.ROTATE --es server 'http://192.168.1.10:3010' --es token 'new-tok_1'",
    );
  });

  it("also hands over every address, in order, and the Server's key, when the command has them", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"), replies: { "am broadcast": 'Broadcast completed: result=0, data="OK: token rotated"' } });
    await rotateToken(deps, { ...p, serverUrls: ["http://192.168.1.10:3010", "https://ruthless.example.com"], serverKey: "MFkwEwYHKoZIzj0C+/AQ==" });
    expect(commands().find((c) => c.startsWith("am broadcast"))).toBe(
      "am broadcast -n me.sandstorm.ruthless.guard/.ProvisionReceiver -a me.sandstorm.ruthless.guard.ROTATE --es server 'http://192.168.1.10:3010' --es token 'new-tok_1'"
      + " --es servers 'http://192.168.1.10:3010 https://ruthless.example.com' --es key 'MFkwEwYHKoZIzj0C+/AQ=='",
    );
  });

  it("leaves the address list out when there is only one address", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"), replies: { "am broadcast": 'Broadcast completed: result=0, data="OK: token rotated"' } });
    await rotateToken(deps, { ...p, serverUrls: ["http://192.168.1.10:3010"] });
    expect(commands().find((c) => c.startsWith("am broadcast"))).not.toContain("--es servers");
  });

  it("fails with the Guard's reason when it refuses the token", async () => {
    adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt"), replies: { "am broadcast": 'Broadcast completed: result=0, data="FAILED: the Server answered 401 to the new token"' } });
    await expect(rotateToken(deps, p)).rejects.toThrow(/answered 401/);
  });

  it("will not run on a tablet without the Guard as Device Owner", async () => {
    cleanTablet();
    await expect(rotateToken(deps, { ...p, serial: "RZ2Y700FRESH" })).rejects.toThrow(/not Device Owner/);
    expect(commands().some((c) => c.startsWith("am broadcast"))).toBe(false);
  });
});

describe("uninstallGuard", () => {
  const withGuard = fixture("tablet-with-guard.txt");
  /** What `dumpsys device_policy` printed on the tablet that has the Guard as Device Owner. */
  const ownerDump = /##owner\n([\s\S]*?)\n##/.exec(withGuard)![1];
  const gone = "Device Policy Manager state:\n  Enabled: true\n";
  const guardTablet = (replies: Record<string, string> = {}) => adb.tablets.push({
    adbSerial: "usb-1", state: "device", facts: withGuard, replies: { "dumpsys device_policy": ownerDump, "pm path": "package:/data/app/guard/base.apk", ...replies },
  });

  it("waits for the Guard to give up Device Owner, then removes it with adb and no prompt", async () => {
    guardTablet();
    let sleeps = 0;
    deps.sleep = async () => {
      if (++sleeps === 3) adb.tablets[0].replies!["dumpsys device_policy"] = gone;
    };
    expect(await uninstallGuard(deps, { serial: "RZ2Y700TEST" })).toBe("Guard removed.");
    expect(sleeps).toBe(3);
    expect(adb.calls).toContain("uninstall usb-1 me.sandstorm.ruthless.guard");
  });

  it("tries the uninstall again while Android still holds the Guard as a device admin, which it does for a second or two after Device Owner goes", async () => {
    guardTablet({ "dumpsys device_policy": gone });
    adb.uninstallError = "Failure [DELETE_FAILED_DEVICE_POLICY_MANAGER]";
    let sleeps = 0;
    deps.sleep = async () => {
      if (++sleeps === 2) adb.uninstallError = undefined;
    };
    expect(await uninstallGuard(deps, { serial: "RZ2Y700TEST" })).toBe("Guard removed.");
    expect(adb.calls.filter((c) => c.startsWith("uninstall"))).toHaveLength(3);
    // Another refusal is not retried for ever.
    adb.uninstallError = "Failure [DELETE_FAILED_DEVICE_POLICY_MANAGER]";
    deps.sleep = async () => {};
    await expect(uninstallGuard(deps, { serial: "RZ2Y700TEST" })).rejects.toThrow(/DELETE_FAILED_DEVICE_POLICY_MANAGER/);
  });

  it("fails, and removes nothing, when the Guard never gives up Device Owner", async () => {
    guardTablet();
    deps.sleep = async () => {};
    await expect(uninstallGuard(deps, { serial: "RZ2Y700TEST" })).rejects.toThrow(/still Device Owner/);
    expect(adb.calls.some((c) => c.startsWith("uninstall"))).toBe(false);
  });

  it("is done when the Guard is already gone, and says why adb refused otherwise", async () => {
    guardTablet({ "dumpsys device_policy": gone, "pm path": "" });
    expect(await uninstallGuard(deps, { serial: "RZ2Y700TEST" })).toBe("The Guard was already gone.");
    expect(adb.calls.some((c) => c.startsWith("uninstall"))).toBe(false);
    adb.tablets[0].replies!["pm path"] = "package:/data/app/guard/base.apk";
    adb.uninstallError = "Failure [INSTALL_FAILED_SOMETHING_ELSE]";
    await expect(uninstallGuard(deps, { serial: "RZ2Y700TEST" })).rejects.toThrow(/INSTALL_FAILED_SOMETHING_ELSE/);
  });

  it("needs the tablet to be there and answering", async () => {
    await expect(uninstallGuard(deps, { serial: "RZ2Y700TEST" })).rejects.toThrow(/not attached/);
    guardTablet();
    adb.tablets[0].state = "unauthorized";
    await expect(uninstallGuard(deps, { serial: "usb-1" })).rejects.toThrow(/allow USB debugging/);
  });
});

describe("updateGuard", () => {
  const upd = (over: Partial<{ version: number; serial: string }> = {}) => ({ serial: "RZ2Y700TEST", version: 35, apkUrl: "http://s:3010/v1/guard.apk", apkSha256: sha(APK), ...over });
  const withGuard = () => adb.tablets.push({ adbSerial: "usb-1", state: "device", facts: fixture("tablet-with-guard.txt") }); // Guard v21.

  it("installs the Server's APK over an older Guard, checked against the hash, and touches nothing else", async () => {
    withGuard();
    expect(await updateGuard(deps, upd())).toBe("Guard updated to version 35.");
    const c = commands().filter((x) => !x.includes("##serial"));
    expect(c[0]).toMatch(/^install usb-1 .*ruthless-guard-.*\.apk$/);
    expect(c.slice(1, 6).map((x) => x.split(" ")[0])).toEqual(["pm", "settings", "settings", "settings", "settings"]); // the screenshot service
    expect(c.slice(6)).toEqual(["cmd uimode night", "settings get secure navigation_mode", "settings get secure edge_enable", "settings get global task_bar"]); // then only looking at the display, which is already right
    expect(downloads).toBe(1);
  });

  it("leaves a Guard that is already on that version alone, without downloading", async () => {
    withGuard();
    expect(await updateGuard(deps, upd({ version: 21 }))).toBe("The Guard is already on version 21.");
    expect(commands().some((c) => c.startsWith("install"))).toBe(false);
    expect(downloads).toBe(0);
  });

  it("will not update a tablet that does not have the Guard as Device Owner", async () => {
    cleanTablet();
    await expect(updateGuard(deps, upd({ serial: "RZ2Y700FRESH" }))).rejects.toThrow(/not Device Owner/);
    expect(downloads).toBe(0);
  });

  it("says why adb refused the install", async () => {
    withGuard();
    adb.installError = "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE]";
    await expect(updateGuard(deps, upd())).rejects.toThrow(/UPDATE_INCOMPATIBLE/);
  });
});
