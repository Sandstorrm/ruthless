import { pbkdf2Sync } from "node:crypto";
import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { buildBundle, createUser, ensureSharedPolicy, getSharedPolicy, getUserPolicy, setPin, setPinOff, setSharedPolicy, setUserPolicy } from "./policies";

let db: Db;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSharedPolicy(db);
});

describe("policy store", () => {
  it("starts the shared policy and a new User policy at version 1", () => {
    const u = createUser(db, "Ada");
    expect(getSharedPolicy(db).version).toBe(1);
    expect(getUserPolicy(db, u.id)?.version).toBe(1);
  });

  it("increments the document version on every edit", () => {
    expect(setSharedPolicy(db, { mode: "blacklist" }).version).toBe(2);
    expect(setSharedPolicy(db, { mode: "whitelist" }).version).toBe(3);
  });

  it("bumps bundleVersion only for affected Users", () => {
    const a = createUser(db, "Ada");
    const b = createUser(db, "Bo");
    const v = (id: string) => buildBundle(db, id)!.bundleVersion;
    const [a0, b0] = [v(a.id), v(b.id)];
    setUserPolicy(db, a.id, { showSystemApps: true });
    expect(v(a.id)).toBeGreaterThan(a0);
    expect(v(b.id)).toBe(b0);
    const a1 = v(a.id);
    setSharedPolicy(db, { apps: ["x"] });
    expect(v(a.id)).toBeGreaterThan(a1);
    expect(v(b.id)).toBeGreaterThan(b0);
  });

  it("returns undefined for an unknown User", () => {
    expect(setUserPolicy(db, "nope", {})).toBeUndefined();
    expect(buildBundle(db, "nope")).toBeUndefined();
  });
});

describe("bundle PIN handling", () => {
  it("never includes a plain PIN and hashes the User PIN over the shared one", () => {
    const u = createUser(db, "Ada");
    setSharedPolicy(db, { pin: "1111" });
    setUserPolicy(db, u.id, { pin: "2222" });
    const b = buildBundle(db, u.id)!;
    expect(JSON.stringify(b)).not.toContain("1111");
    expect(JSON.stringify(b)).not.toContain("2222");
    expect(b.pinHash).not.toBeNull();
    const h = b.pinHash!;
    const check = (pin: string) => pbkdf2Sync(pin, Buffer.from(h.salt, "base64"), h.iterations, 32, "sha256").toString("base64");
    expect(check("2222")).toBe(h.hash);
    expect(check("1111")).not.toBe(h.hash);
  });

  it("falls back to the shared PIN, and to null with none", () => {
    const u = createUser(db, "Ada");
    expect(buildBundle(db, u.id)!.pinHash).toBeNull();
    setSharedPolicy(db, { pin: "1111" });
    expect(buildBundle(db, u.id)!.pinHash).not.toBeNull();
  });

  it("keeps the salt while the PIN is unchanged and rotates it when it changes", () => {
    const u = createUser(db, "Ada");
    setUserPolicy(db, u.id, { pin: "2222" });
    const s1 = buildBundle(db, u.id)!.pinHash!.salt;
    setUserPolicy(db, u.id, { pin: "2222", showSystemApps: true });
    expect(buildBundle(db, u.id)!.pinHash!.salt).toBe(s1);
    setUserPolicy(db, u.id, { pin: "3333" });
    expect(buildBundle(db, u.id)!.pinHash!.salt).not.toBe(s1);
  });

  it("setPin changes only the PIN", () => {
    const u = createUser(db, "Ada");
    setUserPolicy(db, u.id, { showSystemApps: true, alwaysOnApps: ["a"] });
    expect(setPin(db, u.id, "2222")).toBe(true);
    expect(getUserPolicy(db, u.id)).toMatchObject({ pin: "2222", showSystemApps: true, alwaysOnApps: ["a"] });
    expect(setPin(db, "nope", "2222")).toBe(false);
  });

  it("clearing a User's PIN falls back to the shared one, and clearing that leaves none", () => {
    const u = createUser(db, "Ada");
    setPin(db, "shared", "1111");
    setPin(db, u.id, "2222");
    const own = buildBundle(db, u.id)!.pinHash!;
    expect(setPin(db, u.id, null)).toBe(true);
    expect(getUserPolicy(db, u.id)!.pin).toBeUndefined();
    const back = buildBundle(db, u.id)!.pinHash!;
    expect(back.salt).not.toBe(own.salt); // The shared PIN's hash.
    setPin(db, "shared", null);
    expect(getSharedPolicy(db).pin).toBeUndefined();
    expect(buildBundle(db, u.id)!.pinHash).toBeNull();
  });

  it("a User switched off has no PIN whatever the shared one is, and the flag never reaches the device", () => {
    const u = createUser(db, "Ada");
    setPin(db, "shared", "1111");
    setPin(db, u.id, "2222");
    expect(setPinOff(db, u.id)).toBe(true);
    expect(getUserPolicy(db, u.id)).toMatchObject({ pinOff: true });
    expect(getUserPolicy(db, u.id)!.pin).toBeUndefined();
    const b = buildBundle(db, u.id)!;
    expect(b.pinHash).toBeNull();
    expect(JSON.stringify(b)).not.toContain("pinOff");
    expect(buildBundle(db, createUser(db, "Bo").id)!.pinHash).not.toBeNull(); // Others still follow the shared PIN.
    expect(setPinOff(db, "nope")).toBe(false);
  });

  it("setting or clearing a PIN ends Off", () => {
    const u = createUser(db, "Ada");
    setPin(db, "shared", "1111");
    setPinOff(db, u.id);
    setPin(db, u.id, "2222");
    expect(getUserPolicy(db, u.id)).toMatchObject({ pin: "2222" });
    expect(getUserPolicy(db, u.id)!.pinOff).toBeUndefined();
    setPinOff(db, u.id);
    setPin(db, u.id, null);
    expect(getUserPolicy(db, u.id)!.pinOff).toBeUndefined();
    expect(buildBundle(db, u.id)!.pinHash).not.toBeNull(); // Back to the shared PIN.
  });

  it("a cleared shared PIN leaves a User's own PIN working", () => {
    const u = createUser(db, "Ada");
    setPin(db, "shared", "1111");
    setPin(db, u.id, "2222");
    setPin(db, "shared", null);
    expect(buildBundle(db, u.id)!.pinHash).not.toBeNull();
  });
});
