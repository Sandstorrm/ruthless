// The files the Server hands out to Docks: the Dock program, the Guard APK, and the shell scripts that fetch the program.
import { createHash } from "node:crypto";
import { createReadStream } from "node:fs";
import { stat } from "node:fs/promises";
import { join } from "node:path";

/** The Guard APK is a GitHub Release asset that `server/apk/guard.json` pins; the Docker build downloads it into `apk/` (see server/scripts/fetch-guard-apk.mjs). */
export const apkPath = () => process.env.RUTHLESS_APK_PATH ?? join(/*turbopackIgnore: true*/ process.cwd(), "apk", "ruthless-guard.apk");

/**
 * The Dock program, one JavaScript file. The Docker build puts it at `dock/dock.mjs`; in development it is where
 * `npm run build` in `dock/` writes it.
 */
export const dockBundleCandidates = () =>
  process.env.RUTHLESS_DOCK_PATH
    ? [process.env.RUTHLESS_DOCK_PATH]
    : [join(/*turbopackIgnore: true*/ process.cwd(), "dock", "dock.mjs"), join(/*turbopackIgnore: true*/ process.cwd(), "..", "dock", "dist", "dock.mjs")];

export interface FileInfo {
  path: string;
  size: number;
  sha256: string;
}

const cache = new Map<string, { key: string; info: FileInfo }>();

/** Size and SHA-256 of a file, hashed again only when it changes. Null when it does not exist. */
export async function fileInfo(path: string): Promise<FileInfo | null> {
  const s = await stat(path).catch(() => null);
  if (!s?.isFile()) return null;
  const key = `${s.size}:${s.mtimeMs}`;
  const hit = cache.get(path);
  if (hit?.key === key) return hit.info;
  const hash = createHash("sha256");
  for await (const chunk of createReadStream(path)) hash.update(chunk as Buffer);
  const info = { path, size: s.size, sha256: hash.digest("hex") };
  cache.set(path, { key, info });
  return info;
}

export async function dockBundleInfo(): Promise<FileInfo | null> {
  for (const path of dockBundleCandidates()) {
    const info = await fileInfo(path);
    if (info) return info;
  }
  return null;
}

export const apkInfo = () => fileInfo(apkPath());

/** For putting a value inside single quotes in `sh`. */
export const shellQuote = (s: string) => `'${s.replaceAll("'", `'\\''`)}'`;

export type DockScriptMode = "run" | "install";

export const DOCK_MIN_NODE = 22;

export const dockBundleUrl = (serverUrl: string) => `${serverUrl}/v1/dock/dock.mjs`;
export const dockScriptUrl = (serverUrl: string, mode: DockScriptMode) => `${serverUrl}/v1/dock/${mode}.sh`;

/**
 * The script behind the panel's one-liners. The Server URL and the bundle's checksum are written into it, so what
 * it runs is exactly the bundle this Server holds. The same inputs always give the same bytes, so the panel can put the
 * script's own checksum in the command it shows.
 */
export function dockScript(mode: DockScriptMode, serverUrl: string, bundleSha256: string): string {
  const install = mode === "install";
  return `#!/bin/sh
# Ruthless Dock, ${install ? "installed to start on boot" : "run in preview mode"}. Written by the Server at ${serverUrl}.
# Usage: sh ${mode}.sh PAIRING-CODE
set -eu

SERVER=${shellQuote(serverUrl)}
BUNDLE_SHA256=${shellQuote(bundleSha256)}
MIN_NODE=${DOCK_MIN_NODE}
CODE="\${1:-}"

say() { printf '%s\\n' "$*"; }
die() { printf 'Ruthless Dock: %s\\n' "$*" >&2; exit 1; }

node_major() {
  if [ -x "$1" ]; then "$1" -p 'process.versions.node.split(".")[0]' 2>/dev/null || echo 0; else echo 0; fi
}

# Uses a Node of the system if it is new enough. If not, downloads the official build into the Dock's own folder
# (nothing is installed on the system), checked against the checksums nodejs.org publishes.
ensure_node() {
  NODE_BIN="$(command -v node 2>/dev/null || true)"
  [ -n "$NODE_BIN" ] && [ "$(node_major "$NODE_BIN")" -ge "$MIN_NODE" ] && return 0
  NODE_BIN="$DIR/node/bin/node"
  [ "$(node_major "$NODE_BIN")" -ge "$MIN_NODE" ] && return 0

  case "$(uname -s)" in
    Linux) os=linux ;;
    Darwin) os=darwin ;;
    *) die "Node.js $MIN_NODE or newer is needed, and there is no download for $(uname -s). Install it from https://nodejs.org/, then run this command again." ;;
  esac
  case "$(uname -m)" in
    x86_64|amd64) cpu=x64 ;;
    aarch64|arm64) cpu=arm64 ;;
    armv7l) cpu=armv7l ;;
    *) die "Node.js $MIN_NODE or newer is needed, and there is no download for $(uname -m). Install it from https://nodejs.org/, then run this command again." ;;
  esac
  if [ "$os" = "linux" ] && { ls /lib/ld-musl-* /usr/lib/ld-musl-* >/dev/null 2>&1; }; then
    die "Node.js $MIN_NODE or newer is needed. This system uses musl, which the official download does not cover. Install nodejs with the system's package manager, then run this command again."
  fi

  base="https://nodejs.org/dist/latest-v$MIN_NODE.x"
  say "The Dock needs Node.js $MIN_NODE or newer. Downloading it into $DIR/node (about 40 MB), nothing is installed on this system..."
  mkdir -p "$DIR"
  tmp="$DIR/node.download"
  rm -rf "$tmp"
  mkdir -p "$tmp"
  fetch "$base/SHASUMS256.txt" "$tmp/SHASUMS256.txt" || { rm -rf "$tmp"; die "Could not download the Node.js checksums from $base."; }
  file="$(grep -E "  node-v[0-9.]+-$os-$cpu\\.tar\\.gz\$" "$tmp/SHASUMS256.txt" | head -n 1 | cut -d' ' -f3)"
  [ -n "$file" ] || { rm -rf "$tmp"; die "Node.js has no download for $os $cpu."; }
  want="$(grep -F "  $file" "$tmp/SHASUMS256.txt" | head -n 1 | cut -d' ' -f1)"
  fetch "$base/$file" "$tmp/node.tar.gz" || { rm -rf "$tmp"; die "Could not download $file from $base."; }
  if [ "$(sha_of "$tmp/node.tar.gz")" != "$want" ]; then
    rm -rf "$tmp"
    die "The Node.js download does not match the checksum nodejs.org gave. Nothing was run."
  fi
  mkdir "$tmp/node"
  tar -xzf "$tmp/node.tar.gz" -C "$tmp/node" --strip-components=1 || { rm -rf "$tmp"; die "Could not unpack $file."; }
  rm -rf "$DIR/node"
  mv "$tmp/node" "$DIR/node"
  rm -rf "$tmp"
  if [ "$(node_major "$NODE_BIN")" -lt "$MIN_NODE" ]; then
    die "The Node.js download does not run on this system. Install Node.js $MIN_NODE or newer from https://nodejs.org/, then run this command again."
  fi
}

fetch() {
  if command -v curl >/dev/null 2>&1; then curl -fsSL "$1" -o "$2"
  elif command -v wget >/dev/null 2>&1; then wget -q "$1" -O "$2"
  else die "curl or wget is needed to download the Dock."; fi
}

sha_of() {
  if command -v sha256sum >/dev/null 2>&1; then sha256sum "$1" | cut -d' ' -f1
  elif command -v shasum >/dev/null 2>&1; then shasum -a 256 "$1" | cut -d' ' -f1
  else die "sha256sum or shasum is needed to check the download."; fi
}
${install ? `
[ "$(uname -s)" = "Linux" ] && command -v systemctl >/dev/null 2>&1 || die "Installing is for Linux with systemd. Use the run command instead."
DIR="\${XDG_DATA_HOME:-$HOME/.local/share}/ruthless-dock"
` : `
DIR="$PWD/ruthless-dock"
`}
mkdir -p "$DIR"
ensure_node

fetch "$SERVER/v1/dock/dock.mjs" "$DIR/dock.mjs.download"
if [ "$(sha_of "$DIR/dock.mjs.download")" != "$BUNDLE_SHA256" ]; then
  rm -f "$DIR/dock.mjs.download"
  die "The download does not match the checksum the Server gave. Nothing was run."
fi
mv "$DIR/dock.mjs.download" "$DIR/dock.mjs"

set -- --data "$DIR" --server "$SERVER"
if [ -n "$CODE" ]; then set -- "$@" --code "$CODE"; fi
"$NODE_BIN" "$DIR/dock.mjs" link --data "$DIR" || true
${install ? `"$NODE_BIN" "$DIR/dock.mjs" install "$@"
` : `exec "$NODE_BIN" "$DIR/dock.mjs" run "$@"
`}`;
}

/** The computers the panel writes a command for. */
export type DockOs = "linux" | "macos";

/**
 * The line the panel shows. It checks the script against the checksum before running it, since the Server may be plain HTTP.
 * The two differ only in the tool that checks: macOS has had `shasum` for longer than `sha256sum`.
 */
export function dockCommand(mode: DockScriptMode, serverUrl: string, scriptSha256: string, code: string, os: DockOs = "linux"): string {
  const check = os === "macos" ? "shasum -a 256 -c -" : "sha256sum -c -";
  return `f=$(mktemp) && curl -fsSL ${shellQuote(dockScriptUrl(serverUrl, mode))} -o "$f" && echo "${scriptSha256}  $f" | ${check} && sh "$f" ${shellQuote(code)}`;
}

/** The setup link for a computer that was not the one the panel is open on. The code in it is the secret: it works once. */
export const dockSetupUrl = (serverUrl: string, code: string) => `${serverUrl}/d/${code}`;

/** The setup link as someone types it: browsers and curl both assume http, so it is left off. */
export const typedUrl = (url: string) => url.replace(/^http:\/\//, "");

/**
 * What `curl <setup link> | sh` runs: it fetches the run (or, with `sh -s install`, the install) script and starts it
 * with the code. The pipe holds this script on stdin, so the Dock is given the terminal back.
 */
export function dockShortScript(serverUrl: string, code: string): string {
  return `#!/bin/sh
# Ruthless Dock, set up from a one-time link. Written by the Server at ${serverUrl}.
# Add "-s install" after sh to install it to start on boot (Linux with systemd).
set -eu
mode=run
if [ "\${1:-}" = "install" ]; then mode=install; fi
f="$(mktemp)"
curl -fsSL ${shellQuote(`${serverUrl}/v1/dock/`)}"$mode.sh" -o "$f"
if (: </dev/tty) 2>/dev/null; then exec sh "$f" ${shellQuote(code)} </dev/tty; fi
exec sh "$f" ${shellQuote(code)}
`;
}

/** What `curl ... | sh` runs when the link no longer works: it says why. */
export const dockDeadLinkScript = (why: string) => `echo ${shellQuote(`Ruthless Dock: ${why}`)} >&2\nexit 1\n`;

export const sha256Hex = (text: string) => createHash("sha256").update(text).digest("hex");
