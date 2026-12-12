// The Dock's command line: `dock <command> [options]`.

export const COMMANDS = ["run", "pair", "install", "uninstall", "start", "stop", "restart", "status", "logs", "link", "version", "help"] as const;
export type CommandName = (typeof COMMANDS)[number];

export interface Args {
  command: CommandName;
  /** `dock help <topic>`, or the command that `--help` came after. */
  topic?: CommandName;
  server?: string;
  code?: string;
  name?: string;
  data?: string;
  /** Plain log lines instead of the full-screen interface, even in a terminal. */
  noTui: boolean;
  /** `logs`: keep printing new lines. */
  follow: boolean;
  /** `logs`: how many of the latest lines to start with. */
  lines: number;
  /** `uninstall`: do not ask first. */
  yes: boolean;
}

const isCommand = (s: string): s is CommandName => (COMMANDS as readonly string[]).includes(s);

export function parseArgs(argv: string[]): Args {
  const a: Args = { command: "run", noTui: false, follow: false, lines: 50, yes: false };
  let rest = argv;
  let given = false;
  if (rest.length > 0 && !rest[0].startsWith("-")) {
    if (!isCommand(rest[0])) throw new Error(`Unknown command ${rest[0]}. Try: dock help`);
    a.command = rest[0];
    given = true;
    rest = rest.slice(1);
  }
  for (let i = 0; i < rest.length; i++) {
    const arg = rest[i];
    const value = () => {
      const v = rest[++i];
      if (v === undefined) throw new Error(`${arg} needs a value.`);
      return v;
    };
    if (arg === "--server") a.server = value();
    else if (arg === "--code") a.code = value();
    else if (arg === "--name") a.name = value();
    else if (arg === "--data") a.data = value();
    else if (arg === "--no-tui") a.noTui = true;
    else if (arg === "-f" || arg === "--follow") a.follow = true;
    else if (arg === "-n" || arg === "--lines") {
      const n = Number(value());
      if (!Number.isInteger(n) || n < 0) throw new Error(`${arg} needs a whole number.`);
      a.lines = n;
    } else if (arg === "-y" || arg === "--yes") a.yes = true;
    else if (arg === "-h" || arg === "--help") {
      a.topic = given && a.command !== "help" ? a.command : a.topic;
      a.command = "help";
    } else if (!arg.startsWith("-") && a.command === "help" && a.topic === undefined) {
      if (!isCommand(arg)) throw new Error(`Unknown command ${arg}. Try: dock help`);
      a.topic = arg;
    } else if (arg.startsWith("-")) throw new Error(`Unknown option ${arg}. Try: dock help`);
    else throw new Error(`Unexpected ${arg}. Try: dock help`);
  }
  return a;
}
