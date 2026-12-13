import { index, integer, primaryKey, sqliteTable, text } from "drizzle-orm/sqlite-core";
import { DEVICE_ICONS } from "@/lib/device-icons";

// All timestamps are Unix epoch milliseconds, as in the protocol schema.

export const users = sqliteTable("users", {
  id: text("id").primaryKey(),
  name: text("name").notNull().unique(),
  createdAt: integer("created_at").notNull(),
  /** PolicyBundle.bundleVersion. Taken from the global counter whenever the bundle's inputs change. */
  bundleVersion: integer("bundle_version").notNull(),
});

export const devices = sqliteTable("devices", {
  id: text("id").primaryKey(),
  userId: text("user_id").notNull().references(() => users.id, { onDelete: "cascade" }),
  name: text("name").notNull(),
  /** What the panel draws for it: phone, tablet, laptop or desktop. Chosen when the pairing token is made. */
  icon: text("icon", { enum: DEVICE_ICONS }).notNull().default("tablet"),
  platform: text("platform"),
  version: integer("version"),
  osVersion: text("os_version"),
  /** JSON array of capability ids. */
  features: text("features").notNull().default("[]"),
  pairedAt: integer("paired_at").notNull(),
  lastSeenAt: integer("last_seen_at"),
  /** From the latest heartbeat. Null until the device sends one. */
  batteryPercent: integer("battery_percent"),
  charging: integer("charging", { mode: "boolean" }),
  /** Set when the Guard was removed on the tablet and unregistered itself. The device keeps its logs but no longer shows. */
  removedAt: integer("removed_at"),
  /** Set when the admin asked for the device to be removed. The Guard acts on it when it next connects; after 24 hours the server forgets the device. */
  removalRequestedAt: integer("removal_requested_at"),
  /** The tablet's hardware serial, when a Dock set it up. Lets the panel tell which attached tablet is which device. */
  serial: text("serial"),
  /** Since when an online Dock has seen this device's tablet charging without a break. Null when it is not docked (spec: Docking). */
  dockedSince: integer("docked_since"),
  /** Since when the Dock has not seen it docked, while `dockedSince` is still set: a short gap (a USB hiccup) does not end the stay. */
  undockedSince: integer("undocked_since"),
  /** Docking rules apply to this device. Off for a phone or a device that is travelling. */
  dockingEnabled: integer("docking_enabled", { mode: "boolean" }).notNull().default(true),
  /** When the Server last tried to rotate this device's token (the nightly rotation through a Dock). */
  tokenRotatedAt: integer("token_rotated_at"),
  /** The timeout that is on for this device (the whole device locked), if any: see `lib/timeouts.ts`. */
  timeoutId: text("timeout_id"),
  timeoutStartsAt: integer("timeout_starts_at"),
  /** Null while `timeoutId` is set: until it is ended. */
  timeoutEndsAt: integer("timeout_ends_at"),
});

/** A paired Dock (`/v1/dock/*`). Its token lives in `tokens` (kind "dock"). */
export const docks = sqliteTable("docks", {
  id: text("id").primaryKey(),
  name: text("name").notNull(),
  platform: text("platform"),
  hostname: text("hostname"),
  version: integer("version"),
  /** From `DockStatus.adb`: the adb version text and where the binary came from. */
  adbVersion: text("adb_version"),
  adbSource: text("adb_source"),
  pairedAt: integer("paired_at").notNull(),
  lastSeenAt: integer("last_seen_at"),
  /** Set when the admin revoked it. Its token stops working and it no longer shows. */
  revokedAt: integer("revoked_at"),
  /** Set when the admin asked the Dock to uninstall itself. It is revoked when it says it is doing that, or after 24 hours. */
  removalRequestedAt: integer("removal_requested_at"),
});

/** The tablets a Dock last reported (`PUT /v1/dock/status`), replaced as a whole on every report. */
export const dockTablets = sqliteTable(
  "dock_tablets",
  {
    dockId: text("dock_id").notNull().references(() => docks.id, { onDelete: "cascade" }),
    serial: text("serial").notNull(),
    adbSerial: text("adb_serial").notNull(),
    state: text("state", { enum: ["device", "unauthorized", "offline", "no_debugging", "adb_blocked"] }).notNull(),
    /** The name the tablet gives itself, like "Anna". */
    name: text("name"),
    model: text("model"),
    androidVersion: text("android_version"),
    batteryPercent: integer("battery_percent"),
    charging: integer("charging", { mode: "boolean" }),
    accounts: integer("accounts"),
    /** JSON array of the account types signed in, when the Dock said. */
    accountTypes: text("account_types"),
    deviceOwner: text("device_owner"),
    guardInstalled: integer("guard_installed", { mode: "boolean" }),
    guardVersion: integer("guard_version"),
    busy: text("busy"),
    /** What a person still has to do on the device, as the Dock's driver words it (`DockNotice`), and which driver. */
    notice: text("notice"),
    noticeDriver: text("notice_driver"),
    firstSeenAt: integer("first_seen_at").notNull(),
    lastSeenAt: integer("last_seen_at").notNull(),
  },
  (t) => [primaryKey({ columns: [t.dockId, t.serial] })],
);

/** `scope` is "shared" or a user id. */
export const policies = sqliteTable("policies", {
  scope: text("scope").primaryKey(),
  /** The policy document as JSON, without `version`. May include the plain `pin`. */
  doc: text("doc").notNull(),
  version: integer("version").notNull(),
  /** Base64 salt used to hash the `pin` in `doc`. Regenerated whenever the PIN changes. */
  pinSalt: text("pin_salt"),
});

/** Hashed bearer tokens. The plain token is only ever shown once, at creation. */
export const tokens = sqliteTable(
  "tokens",
  {
    id: integer("id").primaryKey({ autoIncrement: true }),
    kind: text("kind", { enum: ["pairing", "device", "admin", "dock_pairing", "dock"] }).notNull(),
    hash: text("hash").notNull().unique(),
    userId: text("user_id").references(() => users.id, { onDelete: "cascade" }),
    deviceId: text("device_id").references(() => devices.id, { onDelete: "cascade" }),
    /** For "dock_pairing" tokens (until used) and "dock" tokens: the Dock. */
    dockId: text("dock_id").references(() => docks.id, { onDelete: "cascade" }),
    label: text("label"),
    /** For pairing tokens made for a Dock's tablet setup: the tablet's serial, copied onto the device that pairs with it. */
    serial: text("serial"),
    /** For pairing tokens: the icon the new device gets. */
    deviceIcon: text("device_icon", { enum: DEVICE_ICONS }),
    createdAt: integer("created_at").notNull(),
    expiresAt: integer("expires_at"),
    usedAt: integer("used_at"),
    revokedAt: integer("revoked_at"),
  },
  (t) => [index("tokens_kind_idx").on(t.kind)],
);

/** Small key/value store: admin password hash, policy counter, lockout state. */
export const settings = sqliteTable("settings", {
  key: text("key").primaryKey(),
  value: text("value").notNull(),
});

/** One row per uploaded Guard log entry (schema/LOGS.md). */
export const logEntries = sqliteTable(
  "log_entries",
  {
    deviceId: text("device_id").notNull().references(() => devices.id, { onDelete: "cascade" }),
    seq: integer("seq").notNull(),
    ts: integer("ts").notNull(),
    bootElapsedMs: integer("boot_elapsed_ms"),
    type: text("type").notNull(),
    /** The entry's `data` as JSON. */
    data: text("data").notNull(),
    prevHash: text("prev_hash").notNull(),
    hash: text("hash").notNull(),
    receivedAt: integer("received_at").notNull(),
  },
  (t) => [primaryKey({ columns: [t.deviceId, t.seq] }), index("log_entries_ts_idx").on(t.ts), index("log_entries_type_idx").on(t.type)],
);

/** The newest entry seen per device. Kept apart from `log_entries` so retention can delete old entries freely. */
export const logChains = sqliteTable("log_chains", {
  deviceId: text("device_id").primaryKey().references(() => devices.id, { onDelete: "cascade" }),
  seq: integer("seq").notNull(),
  hash: text("hash").notNull(),
  ts: integer("ts").notNull(),
});

/** Chain problems found on upload: the tamper blocks. */
export const logFlags = sqliteTable(
  "log_flags",
  {
    id: integer("id").primaryKey({ autoIncrement: true }),
    deviceId: text("device_id").notNull().references(() => devices.id, { onDelete: "cascade" }),
    kind: text("kind", { enum: ["gap", "bad_hash", "bad_prev_hash", "clock_moved_back"] }).notNull(),
    seq: integer("seq").notNull(),
    createdAt: integer("created_at").notNull(),
    /** When an admin dismissed it. A dismissed flag stays (its entries are kept) but no longer raises the alert. */
    dismissedAt: integer("dismissed_at"),
  },
  (t) => [index("log_flags_device_idx").on(t.deviceId, t.seq)],
);

/** The apps a device last reported (`PUT /v1/device/apps`). Replaced as a whole on every report. */
export const deviceApps = sqliteTable(
  "device_apps",
  {
    deviceId: text("device_id").notNull().references(() => devices.id, { onDelete: "cascade" }),
    appId: text("app_id").notNull(),
    label: text("label").notNull(),
    launchable: integer("launchable", { mode: "boolean" }).notNull(),
    system: integer("system", { mode: "boolean" }).notNull(),
    /** When the app was first installed on the device (Unix ms). Null for system apps and from older Guards. */
    installedAt: integer("installed_at"),
  },
  (t) => [primaryKey({ columns: [t.deviceId, t.appId] })],
);

/** Live actions queued for a device or a Dock (`Command` in the protocol schema). A command stays `pending` until its ack arrives. */
export const commands = sqliteTable(
  "commands",
  {
    id: text("id").primaryKey(),
    /** The device it is for. Null for a Dock's command, which has `dockId` instead. */
    deviceId: text("device_id").references(() => devices.id, { onDelete: "cascade" }),
    dockId: text("dock_id").references(() => docks.id, { onDelete: "cascade" }),
    type: text("type").notNull(),
    /** The command's `params` as JSON. */
    params: text("params"),
    issuedAt: integer("issued_at").notNull(),
    expiresAt: integer("expires_at"),
    status: text("status", { enum: ["pending", "done", "failed", "rejected", "expired"] }).notNull().default("pending"),
    ackedAt: integer("acked_at"),
    detail: text("detail"),
  },
  (t) => [index("commands_device_status_idx").on(t.deviceId, t.status), index("commands_dock_status_idx").on(t.dockId, t.status)],
);

/** What a device last reported with `PUT /v1/device/timers`: today's usage per app and its running timed grants. */
export const deviceTimers = sqliteTable("device_timers", {
  deviceId: text("device_id").primaryKey().references(() => devices.id, { onDelete: "cascade" }),
  /** The counting day the usage belongs to (`YYYY-MM-DD`, named by the date the day started on). */
  day: text("day").notNull(),
  /** `{ [appId]: ms }` as JSON. */
  usage: text("usage").notNull(),
  /** `[{ app, endsAt }]` as JSON. */
  grants: text("grants").notNull(),
  /** `{ [appId]: ms }` as JSON: the part of `usage` that was used under a timed grant. */
  granted: text("granted").notNull().default("{}"),
  updatedAt: integer("updated_at").notNull(),
});

/** A penalty a device earned for missing a docking deadline. The policy answer hands the Guard the recent ones. */
export const penalties = sqliteTable(
  "penalties",
  {
    id: text("id").primaryKey(),
    deviceId: text("device_id").notNull().references(() => devices.id, { onDelete: "cascade" }),
    /** The counting day it applies to (`YYYY-MM-DD`, the date the day starts on). */
    day: text("day").notNull(),
    type: text("type", { enum: ["subtract_time", "restricted_day"] }).notNull(),
    minutes: integer("minutes"),
    /** The docking rule that gave it, and the deadline moment that was missed. */
    ruleId: text("rule_id"),
    deadlineAt: integer("deadline_at"),
    createdAt: integer("created_at").notNull(),
  },
  (t) => [index("penalties_device_day_idx").on(t.deviceId, t.day)],
);

/** Each docking deadline is checked once per device and rule. The row says what the check found. */
export const dockingChecks = sqliteTable(
  "docking_checks",
  {
    deviceId: text("device_id").notNull().references(() => devices.id, { onDelete: "cascade" }),
    ruleId: text("rule_id").notNull(),
    /** The deadline moment (epoch ms) that was checked. */
    deadlineAt: integer("deadline_at").notNull(),
    result: text("result", { enum: ["docked", "missed", "not_checked"] }).notNull(),
    checkedAt: integer("checked_at").notNull(),
  },
  (t) => [primaryKey({ columns: [t.deviceId, t.ruleId, t.deadlineAt] })],
);

/**
 * Alerts for the admin: something the admin should hear about (a missed docking deadline, a tamper sign, a new tablet to set up).
 * The history behind `GET /api/admin/alerts` and its stream; `id` is the stream's event id, so a client resumes from the last one it saw.
 * `userId` and `deviceId` are plain text, not references: an alert outlives the device or User it was about.
 */
export const alerts = sqliteTable(
  "alerts",
  {
    id: integer("id").primaryKey({ autoIncrement: true }),
    kind: text("kind").notNull(),
    title: text("title").notNull(),
    text: text("text").notNull(),
    userId: text("user_id"),
    deviceId: text("device_id"),
    dockId: text("dock_id"),
    /** What the kind adds, as JSON (the tamper kind, the penalty, the tablet's serial). */
    data: text("data").notNull().default("{}"),
    /** Raising the same thing again inside the kind's window is skipped, so a repeating cause is one alert. */
    dedupeKey: text("dedupe_key").notNull(),
    createdAt: integer("created_at").notNull(),
  },
  (t) => [index("alerts_dedupe_idx").on(t.dedupeKey, t.createdAt), index("alerts_created_idx").on(t.createdAt)],
);
