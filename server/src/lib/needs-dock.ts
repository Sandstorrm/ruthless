// Client-safe: how the panel names what a device lacks until it has been on a Dock.
import type { Grant } from "./dock-tune";

const NAMES: Record<Grant, string> = {
  usage_access: "daily time limits and usage history",
  screenshots: "screenshots",
  battery: "staying awake in the background",
};

/** The names of the devices that cannot count time in apps until they have been on a Dock. */
export const noUsage = (devices: { name: string; needsDock: Grant[] }[]) => devices.filter((d) => d.needsDock.includes("usage_access")).map((d) => d.name);

/** "daily time limits and usage history, screenshots and staying awake in the background". */
export function needsText(missing: Grant[]): string {
  const names = missing.map((m) => NAMES[m]);
  return names.length < 2 ? names.join("") : `${names.slice(0, -1).join(", ")} and ${names[names.length - 1]}`;
}
