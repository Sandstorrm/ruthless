import { mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { afterEach, beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { buildSetupQr, GUARD_ADMIN_COMPONENT, setupPayload } from "./setup-qr";
import { SERVER_URL_KEY } from "./server-url";
import { setSetting } from "./settings";
import { saveWifi } from "./setup-wifi";
import { fakeApk } from "./fake-apk.test-util";

const P = "android.app.extra.PROVISIONING_";
const base = { serverUrl: "https://mdm.example", checksum: "abc_-123", pairingToken: "tok", wifi: null };

describe("setupPayload", () => {
  it("names the Guard, where to download it and what it is signed with", () => {
    const p = JSON.parse(setupPayload(base));
    expect(p[`${P}DEVICE_ADMIN_COMPONENT_NAME`]).toBe(GUARD_ADMIN_COMPONENT);
    expect(p[`${P}DEVICE_ADMIN_PACKAGE_DOWNLOAD_LOCATION`]).toBe("https://mdm.example/v1/guard.apk");
    expect(p[`${P}DEVICE_ADMIN_SIGNATURE_CHECKSUM`]).toBe("abc_-123");
    expect(p[`${P}LEAVE_ALL_SYSTEM_APPS_ENABLED`]).toBe(true);
  });

  it("hands the Guard the pairing code's fields in the extras bundle", () => {
    expect(JSON.parse(setupPayload(base))[`${P}ADMIN_EXTRAS_BUNDLE`]).toEqual({ ruthless: "pair", server: "https://mdm.example", token: "tok" });
  });

  it("adds the other addresses and the Server's key to the extras when it has them", () => {
    const p = JSON.parse(setupPayload({ ...base, serverUrls: ["https://mdm.example", "http://192.168.1.10:5377"], serverKey: "KEY" }));
    expect(p[`${P}ADMIN_EXTRAS_BUNDLE`]).toEqual({ ruthless: "pair", server: "https://mdm.example", servers: "https://mdm.example http://192.168.1.10:5377", key: "KEY", token: "tok" });
  });

  it("leaves Wi-Fi out when none is saved", () => {
    expect(Object.keys(JSON.parse(setupPayload(base))).filter((k) => k.includes("WIFI"))).toEqual([]);
  });

  it("carries a network, with the hidden flag only when it is set", () => {
    const p = JSON.parse(setupPayload({ ...base, wifi: { ssid: "Home", password: "correct horse", security: "WPA", hidden: false } }));
    expect(p[`${P}WIFI_SSID`]).toBe("Home");
    expect(p[`${P}WIFI_PASSWORD`]).toBe("correct horse");
    expect(p[`${P}WIFI_SECURITY_TYPE`]).toBe("WPA");
    expect(p[`${P}WIFI_HIDDEN`]).toBeUndefined();
    const hidden = JSON.parse(setupPayload({ ...base, wifi: { ssid: "Home", password: null, security: "NONE", hidden: true } }));
    expect(hidden[`${P}WIFI_HIDDEN`]).toBe(true);
    expect(hidden[`${P}WIFI_PASSWORD`]).toBeUndefined();
  });
});

describe("buildSetupQr", () => {
  let db: Db;
  const saved = process.env.RUTHLESS_APK_PATH;
  beforeEach(() => { db = openDb(":memory:"); });
  afterEach(() => { if (saved === undefined) delete process.env.RUTHLESS_APK_PATH; else process.env.RUTHLESS_APK_PATH = saved; });

  it("needs a Server URL that tablets can reach", async () => {
    expect(await buildSetupQr(db, "tok")).toEqual({ error: "server_url_required" });
    setSetting(db, SERVER_URL_KEY, "http://localhost:3000");
    expect(await buildSetupQr(db, "tok")).toEqual({ error: "server_url_loopback" });
  });

  it("needs a signed APK to take the checksum from", async () => {
    setSetting(db, SERVER_URL_KEY, "http://192.168.1.10:3010");
    const file = join(mkdtempSync(join(tmpdir(), "apk-")), "x.apk");
    writeFileSync(file, Buffer.alloc(100, 1));
    process.env.RUTHLESS_APK_PATH = file;
    expect(await buildSetupQr(db, "tok")).toEqual({ error: "apk_missing" });
  });

  it("builds a code from the saved URL, network and the Guard APK on disk", async () => {
    setSetting(db, SERVER_URL_KEY, "http://192.168.1.10:3010");
    saveWifi(db, { ssid: "Home", password: "correct horse" });
    const file = join(mkdtempSync(join(tmpdir(), "apk-")), "guard.apk");
    writeFileSync(file, fakeApk(Buffer.from("the certificate")));
    process.env.RUTHLESS_APK_PATH = file;
    const r = await buildSetupQr(db, "tok");
    if ("error" in r) throw new Error(`unexpected ${r.error}`);
    const p = JSON.parse(r.payload);
    expect(r.wifi).toBe(true);
    expect(p[`${P}WIFI_SSID`]).toBe("Home");
    expect(p[`${P}DEVICE_ADMIN_SIGNATURE_CHECKSUM`]).toMatch(/^[A-Za-z0-9_-]{43}$/);
  });
});
