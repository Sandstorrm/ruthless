# dock

The Dock: one program for any computer with ADB access to the tablets. It lists the tablets plugged in, reports them to the Server, and sets up new ones when the Admin panel asks. TypeScript on Node.js 22 or newer, bundled into one JavaScript file (`dist/dock.mjs`) that the Server hands out. The Server's Docker build makes the bundle; nothing built is committed.

## Use it

The Admin panel does the work: Settings > Docks > Add a Dock shows a command to paste into a terminal on the Dock computer. It downloads the bundle from the Server, checks its SHA-256 and runs it:

- **Try it** runs the Dock from `./ruthless-dock/` and installs nothing. Ctrl+C stops it; delete the folder to remove it.
- **Install** keeps it in `~/.local/share/ruthless-dock/` and starts it on boot as a systemd service (needs sudo; Linux with systemd only).

If Node.js 22 or newer is missing, the script tries `apt-get`, `dnf`, `pacman` or `brew`, and stops with a message when that does not give a new enough Node (an old distro package, say). The command carries the checksum of the script itself, so a script swapped on the way is not run. This all assumes the Server is on a trusted network; plain HTTP can be read there.

By hand: `node dist/dock.mjs --server http://HOST:PORT --code XXXX-XXXX-XXXX`, or run it in a terminal with no options and it asks. `--data DIR` moves its folder, `--name` renames it in the panel, `--pair-only` pairs and exits. Once paired it needs no options. A Dock the panel has revoked exits with status 3, which the systemd unit does not restart.

## What it keeps

In its data folder: `dock.json` (the Server address and the Dock's token, readable by its user only), `acks.json` (the commands it has answered, so a command sent twice runs once), `adb-home/` (adb's key, so tablets stay allowed across restarts, and kept apart from the user's own adb key), `apk/` (the Guard APK it downloaded, named by checksum), and `platform-tools/` when it had to download adb.

## ADB

It runs the real `adb` binary: the one on the PATH, else Google's platform-tools downloaded into its folder (`src/adb/real.ts`, unpacked with a small zip reader). It starts its **own adb server on port 5038**, so another adb on the computer (port 5037) is not disturbed. A tablet's USB interface can only be claimed by one adb server at a time, though: on a computer that also runs its own adb server, a tablet may show up there and not here. On a Dock computer, leave the system adb server stopped. The rest of the program talks to the `Adb` interface in `src/adb/types.ts`, so another way of talking to adb can replace the binary.

A tablet is seen once USB debugging is on and "Allow" has been tapped once on its screen. Facts come from one shell script per tablet (`FACTS_SCRIPT` in `src/adb/parse.ts`, parsed against real `dumpsys` output in `src/adb/fixtures/`): serial, model, Android version, battery, accounts, Device Owner, Guard version.

## Setting up a tablet

Three commands share `src/provision.ts`: `install_guard` (the first half below, ending after usage access), `pair_tablet` (the last step, for a tablet that already has the Guard as Device Owner, with `force` to replace an existing pairing) and `setup_tablet` (both). `setup_tablet`: look at the tablet again, refuse if it has accounts or a Device Owner, download the APK (checksum from the command), `adb install -r`, `dpm set-device-owner me.sandstorm.ruthless.guard/.GuardAdminReceiver`, grant usage access (`appops set ... GET_USAGE_STATS allow`), then send the Guard its server address and pairing token through the same `ProvisionReceiver` broadcast the manual steps use. The result is the Guard's own answer. The Dock only fetches from the Server it was paired with.

## Develop

```bash
cd dock
npm install
npm run build        # dist/dock.mjs, with schema/VERSION written in
npm test
npm run typecheck
```

`server`'s `npm run dev` builds the bundle first, so the panel's commands work in development. Types come from `src/generated/schema.d.ts` (see `schema/README.md`).
