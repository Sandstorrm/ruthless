import { pbkdf2Sync } from "node:crypto";
import { beforeEach, describe, expect, it } from "vitest";
import { openDb, type Db } from "@/db";
import { buildBundle, createUser, ensureSharedPolicy, getSharedPolicy, getUserPolicy, setSharedPolicy, setUserPolicy } from "./policies";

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
});
