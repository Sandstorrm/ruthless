CREATE TABLE `device_apps` (
	`device_id` text NOT NULL,
	`app_id` text NOT NULL,
	`label` text NOT NULL,
	`launchable` integer NOT NULL,
	`system` integer NOT NULL,
	PRIMARY KEY(`device_id`, `app_id`),
	FOREIGN KEY (`device_id`) REFERENCES `devices`(`id`) ON UPDATE no action ON DELETE cascade
);
