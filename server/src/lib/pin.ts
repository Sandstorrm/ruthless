import { pbkdf2Sync, randomBytes } from "node:crypto";
import type { components } from "@/generated/schema";

export type PinHash = components["schemas"]["PinHash"];

const ITERATIONS = 120_000;

export function newPinSalt(): string {
  return randomBytes(16).toString("base64");
}

/** The tablet gets this instead of the PIN. It checks a typed PIN with the same PBKDF2 parameters. */
export function hashPin(pin: string, salt: string): PinHash {
  const hash = pbkdf2Sync(pin, Buffer.from(salt, "base64"), ITERATIONS, 32, "sha256").toString("base64");
  return { algorithm: "pbkdf2-sha256", iterations: ITERATIONS, salt, hash };
}
