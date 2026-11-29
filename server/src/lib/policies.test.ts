import { pbkdf2Sync } from "node:crypto";
import { beforeEach, describe, expect, it } from "vitest";
import { eq } from "drizzle-orm";
import { openDb, type Db } from "@/db";
import { policies } from "@/db/schema";
import { buildBundle, createUser, ensureSharedPolicy, getSharedPolicy, getUserPolicy, setPin, setSharedPolicy, setUserPolicy } from "./policies";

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

  it("a new Server makes a random 6-digit shared PIN, and a User follows it", () => {
    expect(getSharedPolicy(db).pin).toMatch(/^\d{6}$/);
    expect(getSharedPolicy(db).version).toBe(1);
    const u = createUser(db, "Ada");
    expect(buildBundle(db, u.id)!.pinHash).not.toBeNull();
  });

  it("ensureSharedPolicy keeps a PIN that is set, and makes one for an older database without", () => {
    setPin(db, "shared", "1111");
    ensureSharedPolicy(db);
    expect(getSharedPolicy(db).pin).toBe("1111");
    db.update(policies).set({ doc: "{}" }).where(eq(policies.scope, "shared")).run();
    ensureSharedPolicy(db);
    expect(getSharedPolicy(db).pin).toMatch(/^\d{6}$/);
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

  it("clearing a User's PIN falls back to the shared one; clearing the shared PIN makes a new random one", () => {
    const u = createUser(db, "Ada");
    setPin(db, "shared", "1111");
    setPin(db, u.id, "2222");
    const own = buildBundle(db, u.id)!.pinHash!;
    expect(setPin(db, u.id, null)).toBe(true);
    expect(getUserPolicy(db, u.id)!.pin).toBeUndefined();
    const back = buildBundle(db, u.id)!.pinHash!;
    expect(back.salt).not.toBe(own.salt); // The shared PIN's hash.
    setPin(db, "shared", null);
    expect(getSharedPolicy(db).pin).toMatch(/^\d{6}$/);
    expect(buildBundle(db, u.id)!.pinHash).not.toBeNull();
  });

  it("saving the shared policy without a PIN keeps the stored one", () => {
    setPin(db, "shared", "1111");
    setSharedPolicy(db, { mode: "blacklist" });
    expect(getSharedPolicy(db).pin).toBe("1111");
  });

  it("an old pinOff is ignored, dropped on start-up and on the next save, and the User follows the shared PIN", () => {
    const u = createUser(db, "Ada");
    db.update(policies).set({ doc: JSON.stringify({ pinOff: true }) }).where(eq(policies.scope, u.id)).run();
    const b = buildBundle(db, u.id)!;
    expect(b.pinHash).not.toBeNull();
    expect(JSON.stringify(b)).not.toContain("pinOff");
    ensureSharedPolicy(db);
    expect(getUserPolicy(db, u.id)!.pinOff).toBeUndefined();
    setUserPolicy(db, u.id, { pinOff: true });
    expect(getUserPolicy(db, u.id)!.pinOff).toBeUndefined();
  });

  it("a cleared shared PIN leaves a User's own PIN working", () => {
    const u = createUser(db, "Ada");
    setPin(db, "shared", "1111");
    setPin(db, u.id, "2222");
    setPin(db, "shared", null);
    expect(buildBundle(db, u.id)!.pinHash).not.toBeNull();
  });
});
