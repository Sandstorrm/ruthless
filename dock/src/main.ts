// The Dock's command line. It pairs with the Server when needed, then does what the command says. The Admin panel is its user interface.
import { createInterface } from "node:readline/promises";
import { homedir, hostname } from "node:os";
import { join, resolve } from "node:path";
import { ApiError, pairWithServer } from "./api";
import { cleanServerUrl, loadConfig, saveConfig, type DockConfig } from "./config";
import { parseArgs, type Args } from "./args";
import { logsCommand, serviceCommand, statusCommand, uninstallCommand } from "./commands";
import { helpText } from "./help";
import { installDir, installService } from "./install";
import { DATA_ENV, linkLauncher } from "./launcher";
import { logToConsole, logToFile } from "./log";
import { runDock } from "./service";
import { startStatusWriter } from "./status-file";
import { serviceState } from "./systemd";
import { startTui } from "./tui";
import { VERSION } from "./version";
import { realpathSync } from "node:fs";

const defaultDataDir = () => process.env[DATA_ENV] || join(process.env.XDG_DATA_HOME || join(homedir(), ".local", "share"), "ruthless-dock");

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

const real = (p: string) => { try { return realpathSync(p); } catch { return resolve(p); } };

async function main(): Promise<void> {
  const a = parseArgs(process.argv.slice(2));
  const dataDir = resolve(a.data ?? defaultDataDir());
  switch (a.command) {
    case "help":
      return void console.log(helpText(a.topic));
    case "version":
      return void console.log(VERSION); // The build code: the updater compares it (update.ts).
    case "status":
      return void process.exit(await statusCommand({ dataDir }));
    case "logs":
      return logsCommand({ dataDir, lines: a.lines, follow: a.follow });
    case "start":
    case "stop":
    case "restart":
      return serviceCommand(a.command);
    case "uninstall":
      return uninstallCommand({ dataDir, yes: a.yes });
    case "link":
      if (!linkLauncher({ dataDir, node: process.execPath, bundle: process.argv[1] })) process.exitCode = 1;
      return;
  }

  // The rest need a pairing. A code on the command line means "pair (again)", which is what the Admin panel's commands pass.
  let config = loadConfig(dataDir);
  if (!config || a.code) config = await pair(a, dataDir);
  if (a.command === "pair") return;
  if (a.command === "install") return installService({ dataDir, bundle: process.argv[1] });

  // run. Two Docks cannot share one pairing, so a run beside the service that uses these files would fight it.
  if (process.env.RUTHLESS_DOCK_SERVICE !== "1" && real(dataDir) === real(installDir()) && serviceState() === "running") {
    throw new Error("The Dock is already running as a service here. Watch it with: dock logs -f   (or stop it first with: dock stop)");
  }
  logToFile(join(dataDir, "dock.log"));
  const tui = !a.noTui && !!process.stdin.isTTY && !!process.stdout.isTTY;
  if (tui) logToConsole(false); // The interface draws the log itself.
  const handle = runDock({ config, dataDir });
  const stopStatus = startStatusWriter(dataDir, () => handle.state());
  process.once("exit", stopStatus);
  if (tui) startTui({ handle, install: (say, beforeStart) => installService({ dataDir, bundle: process.argv[1], say, beforeStart }) });
}

main().catch((e: unknown) => {
  console.error(`Ruthless Dock: ${e instanceof Error ? e.message : e}`);
  process.exit(1);
});
