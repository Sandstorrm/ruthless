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
  blockUserSwitching: z.boolean().optional(),
  allowUsbDebugging: z.boolean().optional(),
});

const dailyLimitParams: z.ZodType<S["DailyLimitParams"]> = z.strictObject({ app: z.string().min(1), minutes: z.int().min(0) });
const scheduleParams: z.ZodType<S["ScheduleParams"]> = z.strictObject({
  app: z.string().min(1),
  mode: z.enum(["allow", "block"]).optional(),
  days: z.array(z.int().min(1).max(7)).min(1).refine((d) => new Set(d).size === d.length, "days must be unique"),
  from: time,
  to: time,
});

const volumeCapParams: z.ZodType<S["VolumeCapParams"]> = z.strictObject({
  maxPercent: z.int().min(0).max(100),
  headphoneMaxPercent: z.int().min(0).max(100).optional(),
});

const action: z.ZodType<S["Action"]> = z.strictObject({ type: z.string().min(1), params: params.optional() }).superRefine((a, ctx) => {
  if (a.type === "subtract_time" && !(typeof (a.params as { minutes?: unknown } | undefined)?.minutes === "number" && Number.isInteger((a.params as { minutes: number }).minutes) && (a.params as { minutes: number }).minutes >= 1)) {
    ctx.addIssue({ code: "custom", message: "subtract_time needs params.minutes of 1 or more", path: ["params", "minutes"] });
  }
});

const dockingParams: z.ZodType<S["DockingParams"]> = z.strictObject({
  deadline: time,
  durationMinutes: z.int().min(0).max(1440).optional(),
  penalty: action,
});

const rule: z.ZodType<S["Rule"]> = z.strictObject({
  id: z.string().min(1),
  type: z.string().min(1),
  enabled: z.boolean().optional(),
  params,
}).superRefine((r, ctx) => {
  // The rule types the Guard enforces are checked here. Other types are kept as they are: the Guard ignores what it does not know.
  const check = r.type === "daily_limit" ? dailyLimitParams : r.type === "schedule" ? scheduleParams : r.type === "volume_cap" ? volumeCapParams : r.type === "docking" ? dockingParams : undefined;
  const result = check?.safeParse(r.params);
  if (result && !result.success) for (const issue of result.error.issues) ctx.addIssue({ ...issue, path: ["params", ...issue.path] });
});

const appSettings: z.ZodType<S["AppSettings"]> = z.strictObject({
  quickGrantMinutes: z.array(z.int().min(1)).optional(),
});

const timeoutSettings: z.ZodType<S["TimeoutSettings"]> = z.strictObject({
  allow: z.enum(["none", "emergency", "phone", "always"]).optional(),
  message: z.string().max(200).optional(),
  warnMinutes: z.int().min(0).max(30).optional(),
});

// `version` is assigned by the server on every write, so edit requests never carry it.
const commonShape = {
  showSystemApps: z.boolean().optional(),
  timeout: timeoutSettings.optional(),
  alwaysOnApps: appIds.optional(),
  appSettings: z.record(z.string(), appSettings).optional(),
  dailyResetTime: time.optional(),
  restrictions: restrictions.optional(),
  rules: z
    .array(rule)
    .refine((r) => new Set(r.map((x) => x.id)).size === r.length, "rule ids must be unique")
    .optional(),
  pin: z.string().regex(/^\d{4,8}$/).optional(),
};

const newApps: z.ZodType<S["NewApps"]> = z.strictObject({
  access: z.enum(["blocked", "allowed", "always"]).optional(),
  timer: z.strictObject({
    limitMinutes: z.int().min(0).max(1440).optional(),
    windows: z.array(z.strictObject({
      mode: z.enum(["allow", "block"]),
      days: z.array(z.int().min(1).max(7)).min(1).refine((d) => new Set(d).size === d.length, "days must be unique"),
      from: time,
      to: time,
    })).max(50).optional(),
  }).optional(),
});

export const sharedPolicyInput = z.strictObject({
  ...commonShape,
  mode: z.enum(["whitelist", "blacklist"]).optional(),
  apps: appIds.optional(),
  blockedBehaviour: z.enum(["hidden", "greyed"]).optional(),
  newApps: newApps.optional(),
  knownApps: appIds.optional(),
});
export type SharedPolicyInput = z.infer<typeof sharedPolicyInput>;

export const userPolicyInput = z.strictObject({
  ...commonShape,
  pinOff: z.boolean().optional(),
  whitelist: appIds.optional(),
  blacklist: appIds.optional(),
  newApps: newApps.optional(),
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
    installedAt: z.number().int().nonnegative().optional(),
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
  problems: z.array(z.string().max(300)).max(10).optional(),
});

export const commandAcksInput: z.ZodType<S["CommandAcks"]> = z.strictObject({ acks: z.array(commandAckInput).max(100) });

export const liveClientMessageInput: z.ZodType<S["LiveClientMessage"]> = z.strictObject({ type: z.literal("ack"), ack: commandAckInput });

export const heartbeatInput: z.ZodType<S["Heartbeat"]> = z.strictObject({
  batteryPercent: z.int().min(-1).max(100),
  charging: z.boolean(),
  serial: z.string().min(1).max(128).optional(),
  missing: z.array(z.enum(["usage_access", "screenshots", "battery"])).max(10).optional(),
  timeoutDismissed: z.string().min(1).max(64).optional(),
});

export const timersReportInput: z.ZodType<S["TimersReport"]> = z.strictObject({
  day: z.string().regex(/^\d{4}-\d{2}-\d{2}$/),
  usageMs: z.record(z.string().min(1).max(255), z.int().min(0)),
  grantedMs: z.record(z.string().min(1).max(255), z.int().min(0)).optional(),
  grants: z.array(z.strictObject({ app: z.string().min(1).max(255), endsAt: z.int() })).max(200),
});

const grantParams = z.strictObject({ app: z.string().min(1).max(255), minutes: z.int().min(1).max(24 * 60) });
const appParams = z.strictObject({ app: z.string().min(1).max(255) });

export const commandInput = z.strictObject({
  type: z.enum(COMMAND_TYPES),
  params: params.optional(),
  /** How long the device has to run it once it is queued. Omit for no limit. */
  expiresInMs: z.int().min(1000).max(30 * 24 * 60 * 60 * 1000).optional(),
}).superRefine((c, ctx) => {
  // Grants need to say which app and for how long. Other types keep free-form params.
  const check = c.type === "grant_app" || c.type === "extend_grant" ? grantParams : c.type === "revoke_grant" ? appParams : undefined;
  if (check && !check.safeParse(c.params).success) ctx.addIssue({ code: "custom", path: ["params"], message: `${c.type} needs ${check === grantParams ? "an app and minutes from 1 to 1440" : "an app"}` });
});

// ---- docks ----

export const dockPairInput: z.ZodType<S["DockPairRequest"]> = z.strictObject({
  code: z.string().min(1).max(64),
  name: z.string().trim().min(1).max(100).optional(),
  version: z.int().min(0),
  platform: z.string().min(1).max(32),
});

const short = (n: number) => z.string().min(1).max(n);

const dockTablet: z.ZodType<S["DockTablet"]> = z.strictObject({
  serial: short(128),
  adbSerial: short(128),
  state: z.enum(["device", "unauthorized", "offline", "no_debugging", "adb_blocked"]),
  name: short(100).optional(),
  model: short(100).optional(),
  androidVersion: short(40).optional(),
  batteryPercent: z.int().min(-1).max(100).optional(),
  charging: z.boolean().optional(),
  accounts: z.int().min(0).max(1000).optional(),
  accountTypes: z.array(short(128)).max(50).optional(),
  deviceOwner: short(255).optional(),
  guardInstalled: z.boolean().optional(),
  guardVersion: z.int().min(0).optional(),
  busy: short(200).optional(),
  notice: z.strictObject({ driver: short(64), message: short(600) }).optional(),
});

export const dockStatusInput: z.ZodType<S["DockStatus"]> = z.strictObject({
  version: z.int().min(0),
  platform: short(32),
  hostname: short(255).optional(),
  adb: z.strictObject({ version: short(200), source: z.enum(["system", "downloaded"]) }).optional(),
  tablets: z.array(dockTablet).max(100),
});

/** What the panel sends to start a setup. */
export const setupTabletInput = z.strictObject({
  userId: z.string().min(1).optional(),
  newUserName: z.string().trim().min(1).max(100).optional(),
  deviceName: z.string().trim().min(1).max(100),
  deviceIcon: z.enum(["phone", "tablet", "laptop", "desktop"]).optional(),
  replaceDeviceIds: z.array(z.string().min(1)).max(20).optional(),
}).refine((b) => !!b.userId !== !!b.newUserName, "give either userId or newUserName");

/** What the panel sends to pair a tablet that has the Guard. */
export const pairTabletInput = z.strictObject({
  userId: z.string().min(1),
  deviceName: z.string().trim().min(1).max(100),
  deviceIcon: z.enum(["phone", "tablet", "laptop", "desktop"]).optional(),
});
