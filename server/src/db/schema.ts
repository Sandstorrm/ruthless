import { index, integer, sqliteTable, text } from "drizzle-orm/sqlite-core";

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
  platform: text("platform"),
  version: integer("version"),
  osVersion: text("os_version"),
  /** JSON array of capability ids. */
  features: text("features").notNull().default("[]"),
  pairedAt: integer("paired_at").notNull(),
  lastSeenAt: integer("last_seen_at"),
});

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
    kind: text("kind", { enum: ["pairing", "device", "admin"] }).notNull(),
    hash: text("hash").notNull().unique(),
    userId: text("user_id").references(() => users.id, { onDelete: "cascade" }),
    deviceId: text("device_id").references(() => devices.id, { onDelete: "cascade" }),
    label: text("label"),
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
