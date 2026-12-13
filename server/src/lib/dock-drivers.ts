// The Dock's drivers (dock/drivers/): the list `npm run build` in dock/ writes, and the file of each. The Server only
// hands them out; a Dock downloads one when it meets a device it is for, and checks it against the list.
import { readFile } from "node:fs/promises";
import { join } from "node:path";
import type { components } from "@/generated/schema";
import { fileInfo, type FileInfo } from "./dock-files";

export type DockDriver = components["schemas"]["DockDriver"];

/** The Docker build puts them in `dock/drivers/`; in development they are where the Dock's build writes them. */
const driverDirs = () =>
  process.env.RUTHLESS_DRIVERS_PATH
    ? [process.env.RUTHLESS_DRIVERS_PATH]
    : [join(/*turbopackIgnore: true*/ process.cwd(), "dock", "drivers"), join(/*turbopackIgnore: true*/ process.cwd(), "..", "dock", "dist", "drivers")];

async function read(): Promise<{ dir: string; drivers: DockDriver[] } | null> {
  for (const dir of driverDirs()) {
    const text = await readFile(join(/*turbopackIgnore: true*/ dir, "index.json"), "utf8").catch(() => null);
    if (text !== null) return { dir, drivers: (JSON.parse(text) as { drivers: DockDriver[] }).drivers };
  }
  return null;
}

/** Every driver there is, or none in a build without them. */
export async function driverList(): Promise<DockDriver[]> {
  return (await read())?.drivers ?? [];
}

/** The file of one listed driver, or null. Only an id from the list names a file, so a path cannot be asked for. */
export async function driverFile(id: string): Promise<FileInfo | null> {
  const found = await read();
  const driver = found?.drivers.find((d) => d.id === id);
  return found && driver ? fileInfo(join(/*turbopackIgnore: true*/ found.dir, `${driver.id}.mjs`)) : null;
}
