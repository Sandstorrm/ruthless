// What a driver is. A driver handles one maker's way of stopping the Guard: the Dock itself knows nothing about any
// maker. It lives in its own folder here (`index.ts`, `driver.json`), is bundled on its own (build.mjs) and handed out
// by the Server; a Dock downloads it when a device it is for is plugged in. A driver imports nothing from the Dock: all
// it has is what it is given.

export interface DriverContext {
  /** Runs a command on the device, as `adb shell` does. */
  shell(command: string, opts?: { timeoutMs?: number }): Promise<{ code: number; out: string }>;
  /** The app to allow: its package, and its name as lists on the device show it. */
  app: { package: string; label: string };
}

export interface Driver {
  /** Whether the app is allowed on this device already. */
  allowed(ctx: DriverContext): Promise<boolean>;
  /**
   * Allows it. The Dock sees to it that the device is awake and unlocked first, and asks `allowed` again afterwards.
   * A driver that cannot leaves the device showing the place where a person can do it.
   */
  allow(ctx: DriverContext): Promise<void>;
}

/** `driver.json`: what the Dock knows before it has the driver. */
export interface DriverManifest {
  id: string;
  /** How to tell that a device needs this driver: a shell command, and text its answer then holds. */
  detect: { command: string; includes: string };
  /** What a person does when the Dock cannot, in words for the panel, the Admin app and the terminal. */
  manual: string;
}
