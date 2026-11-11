import { createHash } from "node:crypto";
import type { components } from "@/generated/schema";

export type LogEntry = components["schemas"]["LogEntry"];

/** `prevHash` of the first entry in a chain. */
export const GENESIS_HASH = "0".repeat(64);

/** RFC 8785 (JCS) serialisation. Numbers are formatted by JSON.stringify, which is the ES6 form the RFC requires. */
export function canonicalJson(value: unknown): string {
  if (value === null || typeof value !== "object") return JSON.stringify(value);
  if (Array.isArray(value)) return `[${value.map(canonicalJson).join(",")}]`;
  const obj = value as Record<string, unknown>;
  // Default sort compares UTF-16 code units, which is what JCS asks for.
  const keys = Object.keys(obj).filter((k) => obj[k] !== undefined).sort();
  return `{${keys.map((k) => `${JSON.stringify(k)}:${canonicalJson(obj[k])}`).join(",")}}`;
}

/** The hash of an entry (schema/LOGS.md). `hash` itself is not an input. */
export function entryHash(e: Pick<LogEntry, "seq" | "ts" | "bootElapsedMs" | "type" | "data" | "prevHash">): string {
  const text = `${e.seq}|${e.ts}|${e.bootElapsedMs ?? 0}|${e.type}|${canonicalJson(e.data)}|${e.prevHash}`;
  return createHash("sha256").update(text, "utf8").digest("hex");
}
