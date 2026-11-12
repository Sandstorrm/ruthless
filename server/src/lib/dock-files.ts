// The files the Server hands out to Docks: the Dock program, the Guard APK, and the shell scripts that fetch the program.
import { createHash } from "node:crypto";
import { createReadStream } from "node:fs";
import { stat } from "node:fs/promises";
import { join } from "node:path";

/** The Guard APK is built on the dev machine and committed under `server/apk/`, so it ships with every deploy. */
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
  if command -v node >/dev/null 2>&1; then node -p 'process.versions.node.split(".")[0]' 2>/dev/null || echo 0; else echo 0; fi
}

ensure_node() {
  [ "$(node_major)" -ge "$MIN_NODE" ] && return 0
  say "The Dock needs Node.js $MIN_NODE or newer. Trying to install it with this system's package manager..."
  SUDO=""
  if [ "$(id -u)" -ne 0 ] && command -v sudo >/dev/null 2>&1; then SUDO="sudo"; fi
  if command -v apt-get >/dev/null 2>&1; then
    $SUDO apt-get update || true
    $SUDO apt-get install -y nodejs npm || true
  elif command -v dnf >/dev/null 2>&1; then
    $SUDO dnf install -y nodejs || true
  elif command -v pacman >/dev/null 2>&1; then
    $SUDO pacman -S --noconfirm nodejs npm || true
  elif command -v brew >/dev/null 2>&1; then
    brew install node || true
  fi
  if [ "$(node_major)" -lt "$MIN_NODE" ]; then
    die "Node.js $MIN_NODE or newer is needed and could not be installed here. Install it from https://nodejs.org/ (or your system's package manager), then run this command again."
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
ensure_node

mkdir -p "$DIR"
fetch "$SERVER/v1/dock/dock.mjs" "$DIR/dock.mjs.download"
if [ "$(sha_of "$DIR/dock.mjs.download")" != "$BUNDLE_SHA256" ]; then
  rm -f "$DIR/dock.mjs.download"
  die "The download does not match the checksum the Server gave. Nothing was run."
fi
mv "$DIR/dock.mjs.download" "$DIR/dock.mjs"

set -- --data "$DIR" --server "$SERVER"
if [ -n "$CODE" ]; then set -- "$@" --code "$CODE"; fi
${install ? `
NODE_BIN="$(command -v node)"
"$NODE_BIN" "$DIR/dock.mjs" "$@" --pair-only

say "Installing the service (this asks for sudo)..."
UNIT=/etc/systemd/system/ruthless-dock.service
SUDO=""
if [ "$(id -u)" -ne 0 ]; then SUDO="sudo"; fi
$SUDO tee "$UNIT" >/dev/null <<UNIT_EOF
[Unit]
Description=Ruthless Dock
After=network-online.target
Wants=network-online.target

[Service]
User=$(id -un)
ExecStart="$NODE_BIN" "$DIR/dock.mjs" --data "$DIR"
Restart=always
RestartSec=5
# Exit status 3 means the Server revoked this Dock; starting it again would not help.
RestartPreventExitStatus=3

[Install]
WantedBy=multi-user.target
UNIT_EOF
$SUDO systemctl daemon-reload
$SUDO systemctl enable ruthless-dock
$SUDO systemctl restart ruthless-dock
say "The Dock is installed and running. It starts on boot."
` : `
exec node "$DIR/dock.mjs" "$@"
`}`;
}

/** The line the panel shows. It checks the script against the checksum before running it, since the Server may be plain HTTP. */
export function dockCommand(mode: DockScriptMode, serverUrl: string, scriptSha256: string, code: string): string {
  return `f=$(mktemp) && curl -fsSL ${shellQuote(dockScriptUrl(serverUrl, mode))} -o "$f" && echo "${scriptSha256}  $f" | sha256sum -c - && sh "$f" ${shellQuote(code)}`;
}

export const sha256Hex = (text: string) => createHash("sha256").update(text).digest("hex");
