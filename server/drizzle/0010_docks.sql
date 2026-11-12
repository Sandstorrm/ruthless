CREATE TABLE `dock_tablets` (
	`dock_id` text NOT NULL,
	`serial` text NOT NULL,
	`adb_serial` text NOT NULL,
	`state` text NOT NULL,
	`model` text,
	`android_version` text,
	`battery_percent` integer,
	`charging` integer,
	`accounts` integer,
	`device_owner` text,
	`guard_installed` integer,
	`guard_version` integer,
	`busy` text,
	`first_seen_at` integer NOT NULL,
	`last_seen_at` integer NOT NULL,
	PRIMARY KEY(`dock_id`, `serial`),
	FOREIGN KEY (`dock_id`) REFERENCES `docks`(`id`) ON UPDATE no action ON DELETE cascade
);
--> statement-breakpoint
CREATE TABLE `docks` (
	`id` text PRIMARY KEY NOT NULL,
	`name` text NOT NULL,
	`platform` text,
	`hostname` text,
	`version` integer,
	`adb_version` text,
	`adb_source` text,
	`paired_at` integer NOT NULL,
	`last_seen_at` integer,
	`revoked_at` integer
);
--> statement-breakpoint
PRAGMA foreign_keys=OFF;--> statement-breakpoint
CREATE TABLE `__new_commands` (
	`id` text PRIMARY KEY NOT NULL,
	`device_id` text,
	`dock_id` text,
	`type` text NOT NULL,
	`params` text,
	`issued_at` integer NOT NULL,
	`expires_at` integer,
	`status` text DEFAULT 'pending' NOT NULL,
	`acked_at` integer,
	`detail` text,
	FOREIGN KEY (`device_id`) REFERENCES `devices`(`id`) ON UPDATE no action ON DELETE cascade,
	FOREIGN KEY (`dock_id`) REFERENCES `docks`(`id`) ON UPDATE no action ON DELETE cascade
);
--> statement-breakpoint
INSERT INTO `__new_commands`("id", "device_id", "type", "params", "issued_at", "expires_at", "status", "acked_at", "detail") SELECT "id", "device_id", "type", "params", "issued_at", "expires_at", "status", "acked_at", "detail" FROM `commands`;--> statement-breakpoint
DROP TABLE `commands`;--> statement-breakpoint
ALTER TABLE `__new_commands` RENAME TO `commands`;--> statement-breakpoint
PRAGMA foreign_keys=ON;--> statement-breakpoint
CREATE INDEX `commands_device_status_idx` ON `commands` (`device_id`,`status`);--> statement-breakpoint
CREATE INDEX `commands_dock_status_idx` ON `commands` (`dock_id`,`status`);--> statement-breakpoint
ALTER TABLE `devices` ADD `serial` text;--> statement-breakpoint
ALTER TABLE `tokens` ADD `dock_id` text REFERENCES docks(id);--> statement-breakpoint
ALTER TABLE `tokens` ADD `serial` text;