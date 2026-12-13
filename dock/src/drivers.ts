// Where drivers come from (see ../drivers/types.ts): the Dock's own Server, which lists them with a checksum and how to
// recognise their devices. One is downloaded when such a device is first seen, checked, kept in the data folder and
// loaded from there. Only the Server this Dock is paired with is asked: a driver runs with all the rights of the Dock.

import { createHash } from "node:crypto";
import { mkdirSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { join } from "node:path";
import { pathToFileURL } from "node:url";
import type { Driver } from "../drivers/types";
import type { DockDriver } from "./api";
import { log, warn } from "./log";

export interface DriverSource {
  /** The drivers the Server has. The last list is used while the Server cannot be asked. */
  list(): Promise<DockDriver[]>;
  /** The driver itself, downloaded and checked. Throws when it cannot be had. */
  load(info: DockDriver): Promise<Driver>;
}

/** How long a list is used before the Server is asked again, so that an updated driver is picked up. */
const LIST_MS = 10 * 60_000;
const ID = /^[a-z0-9][a-z0-9-]*$/;

const sha256 = (bytes: Buffer) => createHash("sha256").update(bytes).digest("hex");

const usable = (d: DockDriver) => ID.test(d.id) && /^[0-9a-f]{64}$/.test(d.sha256) && !!d.detect?.command && !!d.detect.includes && !!d.manual;

export function serverDrivers(serverUrl: string, dataDir: string, fetchFn: typeof fetch = fetch, now: () => number = Date.now): DriverSource {
  const dir = join(dataDir, "drivers");
  const listFile = join(dir, "index.json");
  const loaded = new Map<string, Driver>();
  let known: DockDriver[] | null = null;
  let askedAt = -Infinity;

  const get = async (path: string) => {
    const res = await fetchFn(`${serverUrl}${path}`, { signal: AbortSignal.timeout(15_000) });
    if (!res.ok) throw new Error(`${path} answered ${res.status}`);
    return Buffer.from(await res.arrayBuffer());
  };
  const save = (file: string, bytes: Buffer | string) => {
    mkdirSync(dir, { recursive: true });
    writeFileSync(`${file}.tmp`, bytes);
    renameSync(`${file}.tmp`, file);
  };

  return {
    async list() {
      if (known && now() - askedAt < LIST_MS) return known;
      try {
        const body = JSON.parse((await get("/v1/dock/drivers")).toString("utf8")) as { drivers?: DockDriver[] };
        known = (body.drivers ?? []).filter(usable);
        askedAt = now();
        save(listFile, JSON.stringify({ drivers: known }));
      } catch (e) {
        if (!known) {
          try {
            known = (JSON.parse(readFileSync(listFile, "utf8")) as { drivers: DockDriver[] }).drivers.filter(usable);
          } catch {
            warn(`Could not get the list of drivers: ${e instanceof Error ? e.message : e}`);
            return [];
          }
        }
        askedAt = now();
      }
      return known;
    },

    async load(info) {
      const have = loaded.get(info.sha256);
      if (have) return have;
      // The checksum is in the name, so an updated driver is a new file, and Node loads it anew.
      const file = join(dir, `${info.id}-${info.sha256.slice(0, 16)}.mjs`);
      let bytes: Buffer | null = null;
      try {
        bytes = readFileSync(file);
      } catch { /* Not here yet. */ }
      if (!bytes || sha256(bytes) !== info.sha256) {
        bytes = await get(`/v1/dock/drivers/${info.id}`);
        if (sha256(bytes) !== info.sha256) throw new Error(`The driver ${info.id} from the Server does not match its checksum.`);
        save(file, bytes);
        log(`Got the driver ${info.id} from the Server.`);
      }
      const driver = ((await import(/* @vite-ignore */ pathToFileURL(file).href)) as { default?: Driver }).default;
      if (typeof driver?.allowed !== "function" || typeof driver.allow !== "function") throw new Error(`${info.id} is not a driver.`);
      loaded.set(info.sha256, driver);
      return driver;
    },
  };
}
