CREATE TABLE `device_timers` (
	`device_id` text PRIMARY KEY NOT NULL,
	`day` text NOT NULL,
	`usage` text NOT NULL,
	`grants` text NOT NULL,
	`updated_at` integer NOT NULL,
	FOREIGN KEY (`device_id`) REFERENCES `devices`(`id`) ON UPDATE no action ON DELETE cascade
);
