// Request validation. Each schema is typed against the generated protocol types, so schema drift fails the build.
import { z } from "zod";
import type { components } from "@/generated/schema";
import { COMMAND_TYPES } from "./commands";

type S = components["schemas"];

const time = z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/);
const appIds = z.array(z.string().min(1)).refine((a) => new Set(a).size === a.length, "must be unique");
const params = z.record(z.string(), z.unknown());

const restrictions: z.ZodType<S["Restrictions"]> = z.strictObject({
  blockFactoryReset: z.boolean().optional(),
  blockSafeMode: z.boolean().optional(),
  blockAddUsers: z.boolean().optional(),
  blockUninstallAgent: z.boolean().optional(),
  blockUnknownSources: z.boolean().optional(),
  blockVpnChanges: z.boolean().optional(),
  blockDateTimeChanges: z.boolean().optional(),
  blockAccountChanges: z.boolean().optional(),
  blockInstalls: z.boolean().optional(),
  allowUsbDebugging: z.boolean().optional(),
});

const rule: z.ZodType<S["Rule"]> = z.strictObject({
  id: z.string().min(1),
  type: z.string().min(1),
  enabled: z.boolean().optional(),
  params,
});

const appSettings: z.ZodType<S["AppSettings"]> = z.strictObject({
  quickGrantMinutes: z.array(z.int().min(1)).optional(),
});

// `version` is assigned by the server on every write, so edit requests never carry it.
const commonShape = {
  showSystemApps: z.boolean().optional(),
  alwaysOnApps: appIds.optional(),
  appSettings: z.record(z.string(), appSettings).optional(),
  dailyResetTime: time.optional(),
  playStoreEnabled: z.boolean().optional(),
  restrictions: restrictions.optional(),
  rules: z
    .array(rule)
    .refine((r) => new Set(r.map((x) => x.id)).size === r.length, "rule ids must be unique")
    .optional(),
  pin: z.string().regex(/^\d{4,8}$/).optional(),
};

export const sharedPolicyInput = z.strictObject({
  ...commonShape,
  mode: z.enum(["whitelist", "blacklist"]).optional(),
  apps: appIds.optional(),
  blockedBehaviour: z.enum(["hidden", "greyed"]).optional(),
});
export type SharedPolicyInput = z.infer<typeof sharedPolicyInput>;

export const userPolicyInput = z.strictObject({
  ...commonShape,
  whitelist: appIds.optional(),
  blacklist: appIds.optional(),
});
export type UserPolicyInput = z.infer<typeof userPolicyInput>;

export const capabilitiesInput: z.ZodType<S["Capabilities"]> = z.strictObject({
  platform: z.enum(["android", "linux"]),
  version: z.int().min(0),
  osVersion: z.string().max(200).optional(),
  features: z.array(z.string().min(1).max(64)).max(200),
});

export const appInventoryInput: z.ZodType<S["AppInventory"]> = z.strictObject({
  apps: z.array(z.strictObject({
    id: z.string().min(1).max(255),
    label: z.string().max(255),
    launchable: z.boolean(),
    system: z.boolean(),
  })).max(5000),
});

export const pairInput: z.ZodType<S["PairRequest"]> = z.strictObject({ pairingToken: z.string().min(1) });

const hex64 = z.string().regex(/^[0-9a-f]{64}$/);

/** Only the shape. The chain itself is checked by `ingestLogs`, which flags rather than rejects. */
export const logUploadInput: z.ZodType<S["LogUpload"]> = z.strictObject({
  entries: z.array(z.strictObject({
    seq: z.number().int().min(1),
    ts: z.number().int().min(0),
    bootElapsedMs: z.number().int().min(0).optional(),
    type: z.string().min(1).max(64),
    data: z.record(z.string(), z.unknown()),
    prevHash: hex64,
    hash: hex64,
  })).max(500),
});

export const commandAckInput: z.ZodType<S["CommandAck"]> = z.strictObject({
  commandId: z.string().min(1).max(64),
  status: z.enum(["done", "failed", "rejected", "expired"]),
  ackedAt: z.int(),
  detail: z.string().max(500).optional(),
});

export const commandAcksInput: z.ZodType<S["CommandAcks"]> = z.strictObject({ acks: z.array(commandAckInput).max(100) });

export const liveClientMessageInput: z.ZodType<S["LiveClientMessage"]> = z.strictObject({ type: z.literal("ack"), ack: commandAckInput });

export const commandInput = z.strictObject({
  type: z.enum(COMMAND_TYPES),
  params: params.optional(),
  /** How long the device has to run it once it is queued. Omit for no limit. */
  expiresInMs: z.int().min(1000).max(30 * 24 * 60 * 60 * 1000).optional(),
});
