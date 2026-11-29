import { pbkdf2Sync, randomBytes, randomInt } from "node:crypto";
import type { components } from "@/generated/schema";

export type PinHash = components["schemas"]["PinHash"];

// Low on purpose. The tablet checks the PIN on the main path of a screen transition and has to answer in well under
// half a second (120,000 rounds took 846 ms on the SM-X610; this takes about 70). A short PIN has too few possibilities for
// more rounds to stop anyone who holds the hash, and the tablet keeps it in the Guard's private storage, so the lockout does the real work.
const ITERATIONS = 10_000;

export function newPinSalt(): string {
  return randomBytes(16).toString("base64");
}

/** The device gets this instead of the PIN. It checks a typed PIN with the same PBKDF2 parameters. */
export function hashPin(pin: string, salt: string): PinHash {
  const hash = pbkdf2Sync(pin, Buffer.from(salt, "base64"), ITERATIONS, 32, "sha256").toString("base64");
  return { algorithm: "pbkdf2-sha256", iterations: ITERATIONS, salt, hash };
}

/** A random 6-digit PIN, leading zeros kept. What the shared PIN becomes when none is set. */
export const randomPin = (): string => String(randomInt(0, 1_000_000)).padStart(6, "0");
