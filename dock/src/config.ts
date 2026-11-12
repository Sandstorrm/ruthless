// What a paired Dock keeps in its data folder.
import { mkdirSync, readFileSync, renameSync, writeFileSync } from "node:fs";
import { join } from "node:path";

export interface DockConfig {
  serverUrl: string;
  dockId: string;
  dockToken: string;
  name: string;
}

const file = (dataDir: string) => join(dataDir, "dock.json");

export function loadConfig(dataDir: string): DockConfig | null {
  try {
    const raw = JSON.parse(readFileSync(file(dataDir), "utf8")) as Partial<DockConfig>;
    if (typeof raw.serverUrl === "string" && typeof raw.dockId === "string" && typeof raw.dockToken === "string") {
      return { serverUrl: raw.serverUrl, dockId: raw.dockId, dockToken: raw.dockToken, name: typeof raw.name === "string" ? raw.name : "Dock" };
    }
  } catch {
    // Missing or unreadable: the Dock is not paired.
  }
  return null;
}

/** The token is a secret, so the file is for this user only. */
export function saveConfig(dataDir: string, config: DockConfig): void {
  mkdirSync(dataDir, { recursive: true });
  const tmp = `${file(dataDir)}.tmp`;
  writeFileSync(tmp, JSON.stringify(config, null, 2), { mode: 0o600 });
  renameSync(tmp, file(dataDir));
}

/** A Server URL typed by hand: http or https, no login, query or trailing slash. Null when it is not usable. */
export function cleanServerUrl(input: string): string | null {
  let url: URL;
  try {
    url = new URL(/^[a-z]+:\/\//i.test(input.trim()) ? input.trim() : `http://${input.trim()}`);
  } catch {
    return null;
  }
  if (url.protocol !== "http:" && url.protocol !== "https:") return null;
  if (!url.hostname || url.username || url.password || url.search || url.hash) return null;
  return url.origin + url.pathname.replace(/\/+$/, "");
}
