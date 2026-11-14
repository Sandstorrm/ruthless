// How the policy editor's Volume card maps onto a `volume_cap` rule (schema/MERGE.md, RULES.md).
//
// Shared policy: at most one cap. A User: Default (follow the shared one), Off (switch it off, a disabled rule that also keeps a later
// shared cap from reaching them) or a cap of their own.
// Their own cap reuses the shared rule's id, because a User rule replaces the shared rule with the same id, whereas a
// second rule would only add to it (the smallest value wins). Rules of any other type pass through untouched.
import type { Rule } from "./merge";

export interface VolumeCap {
  /** Media volume, percent of the range. */
  maxPercent: number;
  /** Media volume while the sound goes to headphones. Absent: the same as `maxPercent`. */
  headphoneMaxPercent?: number;
}

export type UserVolume = { kind: "default" } | { kind: "off" } | { kind: "set"; cap: VolumeCap };

const TYPE = "volume_cap";
export const VOLUME_ID = "volume";

function readCap(r: Rule): VolumeCap | undefined {
  const p = r.params as { maxPercent?: unknown; headphoneMaxPercent?: unknown };
  if (typeof p.maxPercent !== "number") return undefined;
  return { maxPercent: p.maxPercent, ...(typeof p.headphoneMaxPercent === "number" && { headphoneMaxPercent: p.headphoneMaxPercent }) };
}

function capRule(id: string, cap: VolumeCap, enabled?: boolean): Rule {
  return { id, type: TYPE, ...(enabled === false && { enabled: false }), params: { maxPercent: cap.maxPercent, ...(cap.headphoneMaxPercent !== undefined && { headphoneMaxPercent: cap.headphoneMaxPercent }) } };
}

const sameCap = (a: VolumeCap | undefined, b: VolumeCap | undefined) => a?.maxPercent === b?.maxPercent && a?.headphoneMaxPercent === b?.headphoneMaxPercent;

/** The first enabled cap in a rule list, with its rule id. For the shared policy, and for the merged (effective) rules. */
function firstCap(rules: Rule[]): { id: string; cap: VolumeCap } | undefined {
  for (const r of rules) {
    if (r.type !== TYPE || r.enabled === false) continue;
    const cap = readCap(r);
    if (cap) return { id: r.id, cap };
  }
  return undefined;
}

export const volumeFromRules = (rules: Rule[]): VolumeCap | undefined => firstCap(rules)?.cap;

/** [rules] with the volume cap set to [cap], or removed when it is undefined. Other rules stay; the cap keeps its place. */
export function rulesWithVolume(rules: Rule[], cap: VolumeCap | undefined): Rule[] {
  const existing = rules.findIndex((r) => r.type === TYPE);
  const others = rules.filter((r) => r.type !== TYPE);
  if (!cap) return others;
  const rule = capRule(rules[existing]?.id ?? VOLUME_ID, cap);
  return existing < 0 ? [...others, rule] : [...rules.slice(0, existing), rule, ...rules.slice(existing + 1).filter((r) => r.type !== TYPE)];
}

/** A User's choice, read from their rules against the shared ones. */
export function userVolumeFromRules(user: Rule[], shared: Rule[]): UserVolume {
  const s = firstCap(shared);
  for (const r of user) {
    if (r.type !== TYPE) continue;
    const cap = readCap(r);
    if (!cap) continue;
    // A disabled cap rule is "Off", with or without a shared cap: with none it holds the place, so a shared cap set later does not reach this User.
    if (r.enabled === false) return { kind: "off" };
    else if (!sameCap(cap, s?.cap)) {
      return { kind: "set", cap };
    }
  }
  return { kind: "default" };
}

/** [user] with the cap rule written from [choice]. A choice that matches the shared policy writes nothing. */
export function userRulesWithVolume(user: Rule[], choice: UserVolume, shared: Rule[]): Rule[] {
  const s = firstCap(shared);
  const others = user.filter((r) => r.type !== TYPE);
  if (choice.kind === "off") return [...others, capRule(s?.id ?? VOLUME_ID, s?.cap ?? { maxPercent: 60 }, false)];
  if (choice.kind === "set" && !sameCap(choice.cap, s?.cap)) return [...others, capRule(s?.id ?? VOLUME_ID, choice.cap)];
  return others;
}

/** "Media 60%, headphones 40%". */
export function describeVolume(cap: VolumeCap | undefined): string {
  if (!cap) return "No cap";
  const phones = cap.headphoneMaxPercent !== undefined && cap.headphoneMaxPercent < cap.maxPercent ? `, headphones ${cap.headphoneMaxPercent}%` : "";
  return `Media ${cap.maxPercent}%${phones}`;
}
