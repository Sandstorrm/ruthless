import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { clearWifi, getWifi, saveWifi, wifiState } from "./setup-wifi";

let db: Db;
beforeEach(() => { db = openDb(":memory:"); });

describe("setup Wi-Fi", () => {
  it("starts empty", () => {
    expect(wifiState(db)).toEqual({ ssid: null, security: "WPA", hidden: false, passwordSet: false });
    expect(getWifi(db)).toBeNull();
  });

  it("keeps a network, reports only whether a password is set, and hands the password to the code maker", () => {
    expect(saveWifi(db, { ssid: "Home", password: "correct horse" })).toEqual({ ssid: "Home", security: "WPA", hidden: false, passwordSet: true });
    expect(JSON.stringify(wifiState(db))).not.toContain("correct horse");
    expect(getWifi(db)).toEqual({ ssid: "Home", password: "correct horse", security: "WPA", hidden: false });
  });

  it("leaves out what a patch leaves out", () => {
    saveWifi(db, { ssid: "Home", password: "correct horse" });
    saveWifi(db, { hidden: true });
    expect(getWifi(db)).toEqual({ ssid: "Home", password: "correct horse", security: "WPA", hidden: true });
    saveWifi(db, { ssid: "Garden" });
    expect(getWifi(db)?.password).toBe("correct horse");
  });

  it("refuses what Android would not join, and saves nothing", () => {
    expect(saveWifi(db, { ssid: "Home" })).toEqual({ error: "password_required" });
    expect(saveWifi(db, { ssid: "Home", password: "short" })).toEqual({ error: "password_too_short" });
    expect(saveWifi(db, { ssid: "x".repeat(33), password: "correct horse" })).toEqual({ error: "ssid_too_long" });
    expect(saveWifi(db, { ssid: "Home", password: "x".repeat(65) })).toEqual({ error: "password_too_long" });
    expect(wifiState(db).ssid).toBeNull();
  });

  it("counts the name in bytes, not characters", () => {
    expect(saveWifi(db, { ssid: "é".repeat(17), password: "correct horse" })).toEqual({ error: "ssid_too_long" });
  });

  it("refuses a new security type that the saved password does not fit", () => {
    saveWifi(db, { ssid: "Old", password: "1234", security: "NONE" });
    expect(saveWifi(db, { security: "WPA" })).toEqual({ error: "password_required" });
    expect(wifiState(db).security).toBe("NONE");
  });

  it("drops the password for an open network", () => {
    saveWifi(db, { ssid: "Home", password: "correct horse" });
    expect(saveWifi(db, { security: "NONE" })).toMatchObject({ security: "NONE", passwordSet: false });
    expect(getWifi(db)?.password).toBeNull();
  });

  it("clears everything", () => {
    saveWifi(db, { ssid: "Home", password: "correct horse", hidden: true });
    clearWifi(db);
    expect(wifiState(db)).toEqual({ ssid: null, security: "WPA", hidden: false, passwordSet: false });
  });
});
