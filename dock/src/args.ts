// The Dock's command line options.

export interface Args {
  server?: string;
  code?: string;
  name?: string;
  data?: string;
  pairOnly: boolean;
  /** Install to start on boot (Linux with systemd), then exit. */
  install: boolean;
  /** Plain log lines instead of the full-screen interface, even in a terminal. */
  noTui: boolean;
  help: boolean;
  version: boolean;
}

export function parseArgs(argv: string[]): Args {
  const a: Args = { pairOnly: false, install: false, noTui: false, help: false, version: false };
  for (let i = 0; i < argv.length; i++) {
    const arg = argv[i];
    const value = () => {
      const v = argv[++i];
      if (v === undefined) throw new Error(`${arg} needs a value.`);
      return v;
    };
    if (arg === "--server") a.server = value();
    else if (arg === "--code") a.code = value();
    else if (arg === "--name") a.name = value();
    else if (arg === "--data") a.data = value();
    else if (arg === "--pair-only") a.pairOnly = true;
    else if (arg === "--install") a.install = true;
    else if (arg === "--no-tui") a.noTui = true;
    else if (arg === "--help" || arg === "-h") a.help = true;
    else if (arg === "--version") a.version = true;
    else throw new Error(`Unknown option ${arg}. Try --help.`);
  }
  return a;
}
