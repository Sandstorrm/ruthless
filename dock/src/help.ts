// What `dock help` prints.
import type { CommandName } from "./args";
import { VERSION_NAME } from "./version";

const OPTIONS = `Options:
  --data DIR     Where the Dock keeps its files (default: the folder the dock command was made for, else ~/.local/share/ruthless-dock)
  --server URL   The Server's address, for example http://192.168.1.5:3010
  --code CODE    The one-time pairing code from the Admin panel (Settings > Docks)
  --name NAME    What the panel calls this Dock (default: this computer's name)`;

const TOPICS: Record<Exclude<CommandName, "help">, { usage: string; text: string }> = {
  run: {
    usage: "dock run [--server URL --code CODE] [--no-tui]",
    text: `Runs the Dock in this terminal, with a full-screen view of its connection, the tablets it sees and its log (--no-tui prints log lines
instead). If it is not paired yet it asks for the Server's address and a code, or takes them as options. It will not start while the
installed service is running with the same files, since two Docks cannot share one pairing: use dock logs -f to watch that one, or dock stop first.`,
  },
  pair: { usage: "dock pair --server URL --code CODE [--name NAME]", text: "Pairs this Dock with the Server, then exits. A new code pairs it again." },
  install: {
    usage: "dock install [--server URL --code CODE]",
    text: `Installs the Dock to start on boot as a systemd service (Linux; asks for sudo), copying it to ~/.local/share/ruthless-dock.
It also lets the Dock open devices with USB debugging on (a udev rule). Pairs first when given a code. The service runs as you.`,
  },
  uninstall: { usage: "dock uninstall [--yes]", text: "Removes the service (Linux; asks for sudo) and the Dock's files from this computer. Then remove the Dock in the Admin panel too (Settings > Docks)." },
  start: { usage: "dock start", text: "Starts the installed service." },
  stop: { usage: "dock stop", text: "Stops the installed service. It starts again on the next boot." },
  restart: { usage: "dock restart", text: "Restarts the installed service." },
  status: {
    usage: "dock status",
    text: `Shows whether this Dock is paired, whether it is running and connected to the Server, which adb it uses and the tablets it sees.
Exit status: 0 running and connected, 1 not running or not connected, 2 not paired.`,
  },
  logs: { usage: "dock logs [-n LINES] [-f]", text: "Prints the latest lines of the Dock's log (50 by default). With -f it keeps printing new lines until you press Ctrl-C." },
  link: {
    usage: "dock link",
    text: `Makes the dock command (or ruthless-dock, if another command is already called dock) in ~/.local/bin, or /usr/local/bin as root, so it
can be typed from anywhere. It runs with this Dock's own Node and files. The run and install commands from the Admin panel do this for you.`,
  },
  version: { usage: "dock version", text: "Prints the build code (the number, not the name)." },
};

export function helpText(topic?: CommandName): string {
  if (topic && topic !== "help") {
    const t = TOPICS[topic];
    return `Usage: ${t.usage}\n\n${t.text}\n\n${OPTIONS}`;
  }
  return `Ruthless Dock ${VERSION_NAME}

Usage: dock <command> [options]

  run        Run the Dock in this terminal (the default when no command is given)
  status     Show whether it is running, connected, and the tablets it sees
  logs       Show the log (-f to follow)
  pair       Pair with the Server using a code from the Admin panel
  install    Start on boot as a systemd service (Linux)
  uninstall  Remove the service and the Dock's files
  start      Start the installed service
  stop       Stop it
  restart    Restart it
  link       Put the dock command on this computer's PATH
  version    Print the build code
  help       This text, or dock help <command>

${OPTIONS}

The Admin panel is the Dock's user interface; this command only runs it and looks after it. Once paired it needs no options.
The log is also kept in dock.log in the data folder.`;
}
