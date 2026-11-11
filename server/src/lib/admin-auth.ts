// Single admin password. First run: a setup code printed in the server log lets the admin choose it.
import { and, eq, isNull } from "drizzle-orm";
import { randomBytes, randomInt, scrypt as scryptCb, timingSafeEqual } from "node:crypto";
import { promisify } from "node:util";
import type { Db } from "@/db";
import { tokens } from "@/db/schema";
import { deleteSetting, getSetting, setSetting } from "./settings";
import { bearer, hashToken, newToken, safeEqual } from "./tokens";

const scrypt = promisify(scryptCb) as (pw: string, salt: Buffer, keylen: number) => Promise<Buffer>;

export const MAX_FAILURES = 5;
export const LOCKOUT_MS = 15 * 60 * 1000;
export const SESSION_MS = 30 * 24 * 60 * 60 * 1000;
export const MIN_PASSWORD_LENGTH = 8;
export const SESSION_COOKIE = "ruthless_admin";

const K = {
  password: "admin_password_hash",
  setupCode: "admin_setup_code_hash",
  failures: "admin_failed_attempts",
  lockedUntil: "admin_locked_until",
  resetApplied: "admin_reset_applied",
};

export async function hashPassword(password: string): Promise<string> {
  const salt = randomBytes(16);
  const key = await scrypt(password, salt, 64);
  return `scrypt$${salt.toString("base64")}$${key.toString("base64")}`;
}

export async function verifyPassword(password: string, stored: string): Promise<boolean> {
  const [alg, salt, key] = stored.split("$");
  if (alg !== "scrypt" || !salt || !key) return false;
  const expected = Buffer.from(key, "base64");
  const actual = await scrypt(password, Buffer.from(salt, "base64"), expected.length);
  return timingSafeEqual(actual, expected);
}

export function isSetUp(db: Db): boolean {
  return getSetting(db, K.password) !== undefined;
}

// ---- lockout (shared by login and setup, since there is only one password) ----

/** Milliseconds until attempts are allowed again, or 0. */
export function lockedForMs(db: Db, now = Date.now()): number {
  return Math.max(0, Number(getSetting(db, K.lockedUntil) ?? 0) - now);
}

function recordFailure(db: Db, now: number): void {
  const failures = Number(getSetting(db, K.failures) ?? 0) + 1;
  if (failures >= MAX_FAILURES) {
    setSetting(db, K.failures, "0");
    setSetting(db, K.lockedUntil, String(now + LOCKOUT_MS));
  } else {
    setSetting(db, K.failures, String(failures));
  }
}

function clearFailures(db: Db): void {
  deleteSetting(db, K.failures);
  deleteSetting(db, K.lockedUntil);
}

// ---- setup ----

function newSetupCode(): string {
  // No 0/O/1/I so it can be read off a log without mistakes.
  const alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
  const pick = () => Array.from({ length: 4 }, () => alphabet[randomInt(alphabet.length)]).join("");
  return `${pick()}-${pick()}`;
}

/** While no password exists, makes a fresh setup code and prints it. Called at every server start. */
export function ensureSetupCode(db: Db, log: (msg: string) => void = console.log): void {
  if (isSetUp(db)) return;
  const code = newSetupCode();
  setSetting(db, K.setupCode, hashToken(code));
  log(`[ruthless] No admin password set. Open /setup and enter this one-time setup code: ${code}`);
}

export type AuthResult<T = object> =
  | ({ ok: true } & T)
  | { ok: false; reason: "locked"; retryAfterMs: number }
  | { ok: false; reason: "invalid" | "already_setup" | "weak_password" };

export async function completeSetup(db: Db, code: string, password: string, now = Date.now()): Promise<AuthResult> {
  if (isSetUp(db)) return { ok: false, reason: "already_setup" };
  const wait = lockedForMs(db, now);
  if (wait > 0) return { ok: false, reason: "locked", retryAfterMs: wait };
  const stored = getSetting(db, K.setupCode);
  if (!stored || !safeEqual(stored, hashToken(code.trim().toUpperCase()))) {
    recordFailure(db, now);
    return { ok: false, reason: "invalid" };
  }
  if (password.length < MIN_PASSWORD_LENGTH) return { ok: false, reason: "weak_password" };
  setSetting(db, K.password, await hashPassword(password));
  deleteSetting(db, K.setupCode); // the setup page is disabled for good
  clearFailures(db);
  return { ok: true };
}

// ---- login and sessions ----

export async function login(db: Db, password: string, now = Date.now()): Promise<AuthResult<{ token: string; expiresAt: number }>> {
  const wait = lockedForMs(db, now);
  if (wait > 0) return { ok: false, reason: "locked", retryAfterMs: wait };
  const stored = getSetting(db, K.password);
  if (!stored || !(await verifyPassword(password, stored))) {
    recordFailure(db, now);
    return { ok: false, reason: "invalid" };
  }
  clearFailures(db);
  const token = newToken();
  const expiresAt = now + SESSION_MS;
  db.insert(tokens).values({ kind: "admin", hash: hashToken(token), createdAt: now, expiresAt }).run();
  return { ok: true, token, expiresAt };
}

export function logout(db: Db, token: string, now = Date.now()): void {
  db.update(tokens).set({ revokedAt: now }).where(and(eq(tokens.hash, hashToken(token)), eq(tokens.kind, "admin"))).run();
}

export function validSession(db: Db, token: string | null | undefined, now = Date.now()): boolean {
  if (!token) return false;
  const row = db.select().from(tokens).where(and(eq(tokens.hash, hashToken(token)), eq(tokens.kind, "admin"), isNull(tokens.revokedAt))).get();
  return !!row && (row.expiresAt ?? Infinity) > now;
}

export function cookieValue(header: string | null, name: string): string | null {
  for (const part of (header ?? "").split(";")) {
    const [k, ...v] = part.trim().split("=");
    if (k === name) return decodeURIComponent(v.join("="));
  }
  return null;
}

/** The Admin panel sends a cookie, the Admin app a Bearer token. */
export function requestAdminToken(req: Request): string | null {
  return bearer(req) ?? cookieValue(req.headers.get("cookie"), SESSION_COOKIE);
}

// ---- password reset from the environment ----

/**
 * RUTHLESS_ADMIN_RESET=<any value> clears the password and all sessions, which brings back the setup page.
 * It applies once per distinct value, so leaving it set does not wipe the password on every restart.
 */
export function applyEnvReset(db: Db, value = process.env.RUTHLESS_ADMIN_RESET, log: (msg: string) => void = console.warn): boolean {
  if (!value || getSetting(db, K.resetApplied) === value) return false;
  deleteSetting(db, K.password);
  clearFailures(db);
  db.update(tokens).set({ revokedAt: Date.now() }).where(and(eq(tokens.kind, "admin"), isNull(tokens.revokedAt))).run();
  setSetting(db, K.resetApplied, value);
  log("[ruthless] RUTHLESS_ADMIN_RESET applied: the admin password was cleared. Remove the variable once you have set a new one.");
  return true;
}
