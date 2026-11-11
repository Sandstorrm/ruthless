import { beforeEach, describe, expect, it } from "vitest";
import { openDb, sqliteOf, type Db } from "@/db";
import {
  applyEnvReset, completeSetup, ensureSetupCode, isSetUp, LOCKOUT_MS, login, logout, lockedForMs, MAX_FAILURES, SESSION_MS, validSession,
} from "./admin-auth";

let db: Db;
let code: string;
beforeEach(() => {
  db = openDb(":memory:");
  ensureSetupCode(db, (m) => (code = /: ([A-Z0-9]{4}-[A-Z0-9]{4})$/.exec(m)![1]));
});

const setup = () => completeSetup(db, code, "correct horse");

describe("first-run setup", () => {
  it("prints a setup code and has no password yet", () => {
    expect(code).toMatch(/^[A-Z2-9]{4}-[A-Z2-9]{4}$/);
    expect(isSetUp(db)).toBe(false);
  });

  it("rejects a wrong code and a short password", async () => {
    expect(await completeSetup(db, "AAAA-AAAA", "correct horse")).toEqual({ ok: false, reason: "invalid" });
    expect(await completeSetup(db, code, "short")).toEqual({ ok: false, reason: "weak_password" });
    expect(isSetUp(db)).toBe(false);
  });

  it("accepts the code in any case, then disables setup for good", async () => {
    expect(await completeSetup(db, ` ${code.toLowerCase()} `, "correct horse")).toEqual({ ok: true });
    expect(isSetUp(db)).toBe(true);
    expect(await completeSetup(db, code, "another one")).toEqual({ ok: false, reason: "already_setup" });
  });

  it("stores only a hash", async () => {
    await setup();
    const rows = JSON.stringify(sqliteOf(db).prepare("select * from settings").all());
    expect(rows).not.toContain("correct horse");
    expect(rows).not.toContain(code);
  });

  it("does not print a new code once a password exists", async () => {
    await setup();
    let printed = false;
    ensureSetupCode(db, () => (printed = true));
    expect(printed).toBe(false);
  });
});

describe("login and sessions", () => {
  beforeEach(async () => { await setup(); });

  it("logs in, validates the session, and logout revokes it", async () => {
    const r = await login(db, "correct horse");
    if (!r.ok) throw new Error("login failed");
    expect(validSession(db, r.token)).toBe(true);
    logout(db, r.token);
    expect(validSession(db, r.token)).toBe(false);
  });

  it("rejects a wrong password and unknown or missing tokens", async () => {
    expect(await login(db, "wrong")).toEqual({ ok: false, reason: "invalid" });
    expect(validSession(db, "nope")).toBe(false);
    expect(validSession(db, null)).toBe(false);
  });

  it("expires sessions", async () => {
    const now = Date.now();
    const r = await login(db, "correct horse", now);
    if (!r.ok) throw new Error("login failed");
    expect(validSession(db, r.token, now + SESSION_MS - 1)).toBe(true);
    expect(validSession(db, r.token, now + SESSION_MS + 1)).toBe(false);
  });

  it("locks out after repeated failures, even for the right password, then recovers", async () => {
    const now = Date.now();
    for (let i = 0; i < MAX_FAILURES; i++) await login(db, "wrong", now);
    const locked = await login(db, "correct horse", now + 1000);
    expect(locked).toMatchObject({ ok: false, reason: "locked" });
    expect(lockedForMs(db, now + 1000)).toBeGreaterThan(0);
    expect((await login(db, "correct horse", now + LOCKOUT_MS + 1)).ok).toBe(true);
  });

  it("a success resets the failure count", async () => {
    for (let i = 0; i < MAX_FAILURES - 1; i++) await login(db, "wrong");
    expect((await login(db, "correct horse")).ok).toBe(true);
    for (let i = 0; i < MAX_FAILURES - 1; i++) await login(db, "wrong");
    expect(lockedForMs(db)).toBe(0);
  });

  it("locks the setup code guesses too", async () => {
    const fresh = openDb(":memory:");
    ensureSetupCode(fresh, () => {});
    const now = Date.now();
    for (let i = 0; i < MAX_FAILURES; i++) await completeSetup(fresh, "AAAA-AAAA", "correct horse", now);
    expect(await completeSetup(fresh, "AAAA-AAAA", "correct horse", now)).toMatchObject({ reason: "locked" });
  });
});

describe("env reset", () => {
  beforeEach(async () => { await setup(); });

  it("clears the password and sessions once per distinct value", async () => {
    const r = await login(db, "correct horse");
    if (!r.ok) throw new Error("login failed");
    expect(applyEnvReset(db, "r1", () => {})).toBe(true);
    expect(isSetUp(db)).toBe(false);
    expect(validSession(db, r.token)).toBe(false);

    ensureSetupCode(db, (m) => (code = /: ([A-Z0-9]{4}-[A-Z0-9]{4})$/.exec(m)![1]));
    await setup();
    expect(applyEnvReset(db, "r1", () => {})).toBe(false); // same value on restart: no new reset
    expect(isSetUp(db)).toBe(true);
    expect(applyEnvReset(db, "r2", () => {})).toBe(true);
  });

  it("does nothing when unset", () => {
    expect(applyEnvReset(db, undefined, () => {})).toBe(false);
    expect(isSetUp(db)).toBe(true);
  });
});
