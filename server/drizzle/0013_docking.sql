CREATE TABLE `docking_checks` (
	`device_id` text NOT NULL,
	`rule_id` text NOT NULL,
	`deadline_at` integer NOT NULL,
	`result` text NOT NULL,
	`checked_at` integer NOT NULL,
	PRIMARY KEY(`device_id`, `rule_id`, `deadline_at`),
	FOREIGN KEY (`device_id`) REFERENCES `devices`(`id`) ON UPDATE no action ON DELETE cascade
);
--> statement-breakpoint
CREATE TABLE `penalties` (
	`id` text PRIMARY KEY NOT NULL,
	`device_id` text NOT NULL,
	`day` text NOT NULL,
	`type` text NOT NULL,
	`minutes` integer,
	`rule_id` text,
	`deadline_at` integer,
	`created_at` integer NOT NULL,
	FOREIGN KEY (`device_id`) REFERENCES `devices`(`id`) ON UPDATE no action ON DELETE cascade
);
--> statement-breakpoint
CREATE INDEX `penalties_device_day_idx` ON `penalties` (`device_id`,`day`);--> statement-breakpoint
ALTER TABLE `devices` ADD `docked_since` integer;--> statement-breakpoint
ALTER TABLE `devices` ADD `undocked_since` integer;--> statement-breakpoint
ALTER TABLE `devices` ADD `docking_enabled` integer DEFAULT true NOT NULL;--> statement-breakpoint
ALTER TABLE `devices` ADD `token_rotated_at` integer;