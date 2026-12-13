// What `TimeoutControls` needs to know about a device. Pure, so server pages and the panel's client parts share it.
import type { TimeoutState } from "./timeouts";

export interface TimeoutDevice {
  id: string;
  name: string;
  /** Its Guard can do a timeout. */
  capable: boolean;
  timeout: TimeoutState | null;
}

export const timeoutDevices = (devices: { id: string; name: string; features: string[]; timeout: TimeoutState | null }[]): TimeoutDevice[] =>
  devices.map((d) => ({ id: d.id, name: d.name, capable: d.features.includes("timeout"), timeout: d.timeout }));
