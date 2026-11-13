# dock

The Dock: one program for any computer with ADB access to the tablets. It lists the tablets plugged in, reports them to the Server, and sets up new ones when the Admin panel asks. TypeScript on Node.js 22 or newer, bundled into one JavaScript file (`dist/dock.mjs`) that the Server hands out. The Server's Docker build makes the bundle; nothing built is committed.

## Use it

The Admin panel does the work: Settings > Docks > Add a Dock shows a command to paste into a terminal on the Dock computer. It downloads the bundle from the Server, checks its SHA-256 and runs it:

- **Try it** runs the Dock from `./ruthless-dock/` and installs nothing. Ctrl+C stops it; delete the folder to remove it.
- **Install** keeps it in `~/.local/share/ruthless-dock/` and starts it on boot as a systemd service (needs sudo; Linux with systemd only).

If Node.js 22 or newer is missing, the script tries `apt-get`, `dnf`, `pacman` or `brew`, and stops with a message when that does not give a new enough Node (an old distro package, say). The command carries the checksum of the script itself, so a script swapped on the way is not run. This all assumes the Server is on a trusted network; plain HTTP can be read there.

By hand: `node dist/dock.mjs --server http://HOST:PORT --code XXXX-XXXX-XXXX`, or run it in a terminal with no options and it asks. `--data DIR` moves its folder, `--name` renames it in the panel, `--pair-only` pairs and exits, `--install` installs it to start on boot (below) and exits, `--no-tui` prints log lines instead of the full-screen view. Once paired it needs no options. A Dock the panel has revoked exits with status 3, which the systemd unit does not restart.

## The terminal interface

Run in a terminal, the Dock takes the screen (`src/tui.ts`, plain ANSI, no libraries): its Server and connection, adb and when the Server last heard from it, the tablets it sees with what each needs (waiting for Allow, accounts, Guard installed, ready to set up) and its log. Keys: **i** installs it, **l** shows the whole log (arrows, PgUp and PgDn scroll, End goes back to the newest, Esc returns), **q** or Ctrl+C quits. With no terminal (a service, a pipe) or `--no-tui` it prints log lines instead. Either way the log is also written to `dock.log` in the data folder (cut down when it passes 2 MB).

**i** asks first, then (`src/install.ts`, Linux with systemd) copies the Dock to `~/.local/share/ruthless-dock/` with its pairing and adb key, so the panel sees the same Dock and the tablets stay allowed, writes `/etc/systemd/system/ruthless-dock.service` (running as you, with `--no-tui`), enables it, stops this preview and starts the service. sudo asks for your password in the terminal; the interface steps aside while it does, and comes back with the error in the log if something fails before the preview stops. The panel's install command ends in the same `--install`.

## What it keeps

In its data folder: `dock.json` (the Server address and the Dock's token, readable by its user only), `acks.json` (the commands it has answered, so a command sent twice runs once), `adb-home/` (adb's key, so tablets stay allowed across restarts, and kept apart from the user's own adb key), `apk/` (the Guard APK it downloaded, named by checksum), and `platform-tools/` when it had to download adb.

## ADB

It runs the real `adb` binary: the one on the PATH, else Google's platform-tools downloaded into its folder (`src/adb/real.ts`, unpacked with a small zip reader). It starts its **own adb server on port 5038**, so another adb on the computer (port 5037) is not disturbed. A tablet's USB interface can only be claimed by one adb server at a time, though: on a computer that also runs its own adb server, a tablet may show up there and not here. On a Dock computer, leave the system adb server stopped. The rest of the program talks to the `Adb` interface in `src/adb/types.ts`, so another way of talking to adb can replace the binary.

A tablet is seen once USB debugging is on and "Allow" has been tapped once on its screen. With USB debugging off a tablet only offers file transfer, which adb cannot list, so on Linux the Dock also reads the USB tree (`src/usb.ts`, `/sys/bus/usb/devices`) for an Android device (a known phone or tablet maker, or a product that calls itself Android) with a file-transfer interface and no adb interface, and reports it as `no_debugging`. A device that does offer adb but that the Dock's adb does not list is reported as `adb_blocked`: the usual cause is another adb server on the computer (the default one on port 5037) claiming the USB device first when it re-enumerates, for example right after debugging is turned on, since only one process can hold it. On macOS it does not look, so such a tablet stays invisible there. A `scan` message from the Server (a Guard's charger went in or out) makes the Dock look at its tablets and report at once; scans never overlap. The facts are read in full every 30 seconds, but the battery (so charging, which is what docking is) is read on every 3 second scan, and a change is reported at once. Facts come from one shell script per tablet (`FACTS_SCRIPT` in `src/adb/parse.ts`, parsed against real `dumpsys` output in `src/adb/fixtures/`): serial, model, Android version, battery, accounts, Device Owner, Guard version.

## Setting up a tablet

A seventh command, `update_guard_adb` (version 35), is the fallback for a docked tablet whose Guard did not update itself: it checks the Guard is Device Owner, skips the work if the tablet already reports that version, downloads the APK (checksum from the command) and runs `adb install -r`; a docked tablet allows installs, so Block installs does not stop it. The Guard restarts itself when replaced. A sixth command, `type_password` (version 34), types the Quick sign in password into the field that has focus on the tablet, for the "Type password" button, and `type_email` (version 38) types the Quick sign in email the same way, for "Type email" (an email has no spaces, and is not a secret, so it stays in the command): `adb shell input text`, in chunks of at most 16 characters, with a space written as `%s` and a `%` typed on its own (so a `%` before an `s` cannot become a space). It never touches the clipboard, and the password is not logged, shown as progress, or put in an error; only printable ASCII can be typed, and anything else is rejected. `install_guard`, `pair_tablet` and `setup_tablet` also exempt the Guard from battery optimization over ADB (`cmd deviceidle whitelist +pkg`, and `appops set ... RUN_ANY_IN_BACKGROUND` and `RUN_IN_BACKGROUND allow`), then check the Doze whitelist; if the Guard is not on it the command still succeeds and its result says so. They also allow screenshots (version 37, `allowScreenshots`): `pm grant ... WRITE_SECURE_SETTINGS`, then the Guard's `ScreenshotService` is added to `enabled_accessibility_services` (existing entries kept) and `accessibility_enabled` set to 1, with the same kind of note if it did not take. `update_guard_adb` does it too, and `rotate_token` does it quietly (the answer stays the Guard's), so a tablet set up before version 37 gets it the first night it is docked. A fifth command, `rotate_token` (version 33), is the nightly token rotation: it checks the Guard is Device Owner on the tablet, then sends the Guard a new device token and the Server's current address with `am broadcast ... -a me.sandstorm.ruthless.guard.ROTATE`; the Guard tries them against the Server and answers `OK` only if accepted, which is the ack's detail. Unlike the others it may point at an address other than the one the Dock was paired with, since handing over the current address is its point. Four commands share `src/provision.ts`. The fourth, `uninstall_guard`, is for a removed device whose tablet is docked: the Dock waits (up to 6 minutes, since a Guard with no live connection only syncs every 5, looking every 2 seconds at `dumpsys device_policy`) for the Guard to give up Device Owner, which the Guard does itself when it hears the removal, then runs `adb uninstall`, with no prompt on the tablet. The other three: `install_guard` (the first half below, ending after usage access), `pair_tablet` (the last step, for a tablet that already has the Guard as Device Owner, with `force` to replace an existing pairing) and `setup_tablet` (both). `setup_tablet`: look at the tablet again, refuse if it has accounts or a Device Owner, download the APK (checksum from the command), `adb install -r`, `dpm set-device-owner me.sandstorm.ruthless.guard/.GuardAdminReceiver`, grant usage access (`appops set ... GET_USAGE_STATS allow`), then send the Guard its server address and pairing token through the same `ProvisionReceiver` broadcast the manual steps use. The result is the Guard's own answer. The Dock only fetches from the Server it was paired with.

## Develop

```bash
cd dock
npm install
npm run build        # dist/dock.mjs, with schema/VERSION written in
npm test
npm run typecheck
```

`server`'s `npm run dev` builds the bundle first, so the panel's commands work in development. Types come from `src/generated/schema.d.ts` (see `schema/README.md`).
