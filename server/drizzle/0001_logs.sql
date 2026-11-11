CREATE TABLE `log_chains` (
	`device_id` text PRIMARY KEY NOT NULL,
	`seq` integer NOT NULL,
	`hash` text NOT NULL,
	`ts` integer NOT NULL,
	FOREIGN KEY (`device_id`) REFERENCES `devices`(`id`) ON UPDATE no action ON DELETE cascade
);
--> statement-breakpoint
CREATE TABLE `log_entries` (
	`device_id` text NOT NULL,
	`seq` integer NOT NULL,
	`ts` integer NOT NULL,
	`boot_elapsed_ms` integer,
	`type` text NOT NULL,
	`data` text NOT NULL,
	`prev_hash` text NOT NULL,
	`hash` text NOT NULL,
	`received_at` integer NOT NULL,
	PRIMARY KEY(`device_id`, `seq`),
	FOREIGN KEY (`device_id`) REFERENCES `devices`(`id`) ON UPDATE no action ON DELETE cascade
);
--> statement-breakpoint
CREATE INDEX `log_entries_ts_idx` ON `log_entries` (`ts`);--> statement-breakpoint
CREATE INDEX `log_entries_type_idx` ON `log_entries` (`type`);--> statement-breakpoint
CREATE TABLE `log_flags` (
	`id` integer PRIMARY KEY AUTOINCREMENT NOT NULL,
	`device_id` text NOT NULL,
	`kind` text NOT NULL,
	`seq` integer NOT NULL,
	`created_at` integer NOT NULL,
	FOREIGN KEY (`device_id`) REFERENCES `devices`(`id`) ON UPDATE no action ON DELETE cascade
);
--> statement-breakpoint
CREATE INDEX `log_flags_device_idx` ON `log_flags` (`device_id`,`seq`);