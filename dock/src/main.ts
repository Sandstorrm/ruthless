// The Dock's command line. It pairs with the Server when needed, then runs. The Admin panel is its user interface.
import { createInterface } from "node:readline/promises";
import { homedir, hostname } from "node:os";
import { join, resolve } from "node:path";
import { ApiError, pairWithServer } from "./api";
import { cleanServerUrl, loadConfig, saveConfig, type DockConfig } from "./config";
import { parseArgs, type Args } from "./args";
import { installService } from "./install";
import { logToConsole, logToFile } from "./log";
import { runDock } from "./service";
import { startTui } from "./tui";
import { VERSION, VERSION_NAME } from "./version";

const HELP = `Ruthless Dock ${VERSION_NAME}

Usage: dock.mjs [options]

  --server URL   The Server's address, for example http://192.168.1.5:3010
  --code CODE    The one-time pairing code from the Admin panel (Settings > Docks)
  --name NAME    What the panel calls this Dock (default: this computer's name)
  --data DIR     Where the Dock keeps its files (default: ~/.local/share/ruthless-dock)
  --pair-only    Pair, then exit instead of running
  --install      Install to start on boot as a systemd service (Linux; asks for sudo), then exit
  --no-tui       Print log lines instead of the full-screen interface
  --version      Print the build code (the number, not the name)

With no options in a terminal it asks for the address and code, then shows a full-screen view of the Dock: its
connection, the tablets it sees and its log, with keys to install it (i), see the whole log (l) and quit (q).
Once paired it needs none of them. The log is also kept in dock.log in the data folder.`;

const defaultDataDir = () => join(process.env.XDG_DATA_HOME || join(homedir(), ".local", "share"), "ruthless-dock");

async function ask(question: string, fallback?: string): Promise<string> {
  const rl = createInterface({ input: process.stdin, output: process.stdout });
  try {
    return (await rl.question(fallback ? `${question} [${fallback}]: ` : `${question}: `)).trim() || fallback || "";
  } finally {
    rl.close();
  }
}

async function pair(a: Args, dataDir: string): Promise<DockConfig> {
  const interactive = process.stdin.isTTY && process.stdout.isTTY;
  let serverUrl = a.server ? cleanServerUrl(a.server) : null;
  if (a.server && !serverUrl) throw new Error(`"${a.server}" is not a usable Server address.`);
  let code = a.code;
  if (!interactive && (!serverUrl || !code)) throw new Error("This Dock is not paired. Run it in a terminal, or pass --server and --code (the Admin panel shows both in Settings > Docks).");
  while (!serverUrl) {
    serverUrl = cleanServerUrl(await ask("Server address (for example http://192.168.1.5:3010)"));
    if (!serverUrl) console.log("That is not a usable address.");
  }
  if (!code) code = await ask("Pairing code from the Admin panel (Settings > Docks > Add a Dock)");
  const name = a.name?.trim() || hostname();
  try {
    const paired = await pairWithServer(serverUrl, code, { name, version: VERSION, platform: process.platform });
    const config = { serverUrl, dockId: paired.dockId, dockToken: paired.dockToken, name };
    saveConfig(dataDir, config);
    console.log(`Paired with ${serverUrl} as "${name}".`);
    return config;
  } catch (e) {
    if (e instanceof ApiError && e.status === 401) throw new Error("The Server did not accept that code. It may have expired (they last 10 minutes) or been used already. Make a new one in the Admin panel.");
    if (e instanceof ApiError && e.status === 429) throw new Error("Too many wrong codes. Wait a few minutes and try again.");
    throw new Error(`Could not reach the Server at ${serverUrl}: ${e instanceof Error ? e.message : e}`);
  }
}

async function main(): Promise<void> {
  const a = parseArgs(process.argv.slice(2));
  if (a.help) return void console.log(HELP);
  if (a.version) return void console.log(VERSION); // The build code: the updater compares it (update.ts).
  const dataDir = resolve(a.data ?? defaultDataDir());
  let config = loadConfig(dataDir);
  // A code on the command line means "pair (again)", which is what the Admin panel's commands pass.
  if (!config || a.code) config = await pair(a, dataDir);
  if (a.pairOnly) return;
  if (a.install) return installService({ dataDir, bundle: process.argv[1] });
  logToFile(join(dataDir, "dock.log"));
  const tui = !a.noTui && !!process.stdin.isTTY && !!process.stdout.isTTY;
  if (tui) logToConsole(false); // The interface draws the log itself.
  const handle = runDock({ config, dataDir });
  if (tui) startTui({ handle, install: (say, beforeStart) => installService({ dataDir, bundle: process.argv[1], say, beforeStart }) });
}

main().catch((e: unknown) => {
  console.error(`Ruthless Dock: ${e instanceof Error ? e.message : e}`);
  process.exit(1);
});
