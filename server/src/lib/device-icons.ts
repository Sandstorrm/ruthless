/** What the panel draws for a device. Chosen when the pairing token is made. */
export const DEVICE_ICONS = ["phone", "tablet", "laptop", "desktop"] as const;
export type DeviceIcon = (typeof DEVICE_ICONS)[number];
