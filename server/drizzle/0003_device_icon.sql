ALTER TABLE `devices` ADD `icon` text DEFAULT 'tablet' NOT NULL;--> statement-breakpoint
ALTER TABLE `tokens` ADD `device_icon` text;