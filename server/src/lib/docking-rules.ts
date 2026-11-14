// How the policy editor's Docking card maps onto a `docking` rule (schema/MERGE.md, RULES.md). Same shape as volume-rules.ts.
//
// A rule's penalty is subtract_time, restricted_day, or none: a miss is then only logged. The Server gives a penalty only for
// the first two, so `none` needs nothing there.
// Shared policy: at most one docking rule. A User: Default (follow the shared one), Off (switch it off) or their own. Their own
// reuses the shared rule's id, so it replaces it; Off is the same rule, disabled, which is also what keeps a shared rule
// switched on later from reaching them. Rules of any other type pass through untouched.
import type { Rule } from "./merge";

export type PenaltyChoice = { type: "subtract_time"; minutes: number } | { type: "restricted_day" } | { type: "none" };

export interface DockingConfig {
  /** Time of day the tablet has to be docked, "HH:mm". */
  deadline: string;
  /** How long it has to stay docked after the deadline. 0: docked at the deadline is enough. */
  durationMinutes: number;
  penalty: PenaltyChoice;
}

export type UserDocking = { kind: "default" } | { kind: "off" } | { kind: "set"; config: DockingConfig };

const TYPE = "docking";
export const DOCKING_ID = "docking";

/** What a switched-on rule starts as. */
export const FIRST_DOCKING: DockingConfig = { deadline: "21:00", durationMinutes: 0, penalty: { type: "subtract_time", minutes: 30 } };

function readConfig(r: Rule): DockingConfig | undefined {
  const p = r.params as { deadline?: unknown; durationMinutes?: unknown; penalty?: { type?: unknown; params?: { minutes?: unknown } } };
  if (typeof p.deadline !== "string") return undefined;
  const minutes = p.penalty?.params?.minutes;
  const penalty: PenaltyChoice | undefined = p.penalty?.type === "restricted_day" ? { type: "restricted_day" } : p.penalty?.type === "none" ? { type: "none" }
    : p.penalty?.type === "subtract_time" && typeof minutes === "number" ? { type: "subtract_time", minutes } : undefined;
  if (!penalty) return undefined;
  return { deadline: p.deadline, durationMinutes: typeof p.durationMinutes === "number" ? p.durationMinutes : 0, penalty };
}

function configRule(id: string, c: DockingConfig, enabled?: boolean): Rule {
  return {
    id, type: TYPE, ...(enabled === false && { enabled: false }),
    params: {
      deadline: c.deadline, ...(c.durationMinutes > 0 && { durationMinutes: c.durationMinutes }),
      penalty: c.penalty.type === "restricted_day" ? { type: "restricted_day" } : c.penalty.type === "none" ? { type: "none" } : { type: "subtract_time", params: { minutes: c.penalty.minutes } },
    },
  };
}

const sameConfig = (a: DockingConfig | undefined, b: DockingConfig | undefined) => JSON.stringify(a) === JSON.stringify(b);

function firstConfig(rules: Rule[]): { id: string; config: DockingConfig } | undefined {
  for (const r of rules) {
    if (r.type !== TYPE || r.enabled === false) continue;
    const config = readConfig(r);
    if (config) return { id: r.id, config };
  }
  return undefined;
}

export const dockingFromRules = (rules: Rule[]): DockingConfig | undefined => firstConfig(rules)?.config;

/** [rules] with the docking rule set to [config], or removed when it is undefined. Other rules stay; the docking rule keeps its place. */
export function rulesWithDocking(rules: Rule[], config: DockingConfig | undefined): Rule[] {
  const existing = rules.findIndex((r) => r.type === TYPE);
  const others = rules.filter((r) => r.type !== TYPE);
  if (!config) return others;
  const rule = configRule(rules[existing]?.id ?? DOCKING_ID, config);
  return existing < 0 ? [...others, rule] : [...rules.slice(0, existing), rule, ...rules.slice(existing + 1).filter((r) => r.type !== TYPE)];
}

/** A User's choice, read from their rules against the shared ones. */
export function userDockingFromRules(user: Rule[], shared: Rule[]): UserDocking {
  const s = firstConfig(shared);
  for (const r of user) {
    if (r.type !== TYPE) continue;
    const config = readConfig(r);
    if (!config) continue;
    // A disabled docking rule is "Off", with or without a shared rule: with none it still holds the place, so a shared rule switched on later does not reach this User.
    if (r.enabled === false) return { kind: "off" };
    else if (!sameConfig(config, s?.config)) {
      return { kind: "set", config };
    }
  }
  return { kind: "default" };
}

/** [user] with the docking rule written from [choice]. A choice that matches the shared policy writes nothing. */
export function userRulesWithDocking(user: Rule[], choice: UserDocking, shared: Rule[]): Rule[] {
  const s = firstConfig(shared);
  const others = user.filter((r) => r.type !== TYPE);
  if (choice.kind === "off") return [...others, configRule(s?.id ?? DOCKING_ID, s?.config ?? FIRST_DOCKING, false)];
  if (choice.kind === "set" && !sameConfig(choice.config, s?.config)) return [...others, configRule(s?.id ?? DOCKING_ID, choice.config)];
  return others;
}

/** "Docked at 21:00 and for 30 min after; 30 min off the limits next day". */
export function describeDocking(c: DockingConfig | undefined): string {
  if (!c) return "No docking rule";
  const stay = c.durationMinutes > 0 ? ` and for ${c.durationMinutes} min after` : "";
  const penalty = c.penalty.type === "restricted_day" ? "a restricted day next day" : c.penalty.type === "none" ? "no penalty" : `${c.penalty.minutes} min off the limits next day`;
  return `Docked at ${c.deadline}${stay}; ${penalty}`;
}
