# server

Next.js (App Router) server and Admin panel, with SQLite. Deployment is in `DEPLOY.md`.

## Develop

Needs Node 22 or newer.

```bash
cd server
npm install
npm run dev        # http://localhost:3000, database in server/data/ruthless.db (builds the Dock bundle first, see below)
npm run build && npm start   # production mode, same server as the Docker image
npm test
npm run typecheck
```

On first start with no admin password, the log prints a one-time setup code. Open `/setup`, enter it, and choose the password.

## Admin panel

Part of the Next.js app, behind the admin login. Pages: Home (`/`), shared policy (`/policy`), a User and their policy (`/users/{id}`), Logs (`/logs`) and Settings (`/settings`: appearance and log out). The offline PIN is a row in the policy settings card on the shared policy page (everyone) and on each User's page (their override); Change opens a dialog. "Package names" is a switch in the policy editor. Pages read the database directly; the buttons call the `/api/admin` endpoints below. Policy editors only touch the fields they show, and send back the rest of the document unchanged.

The look is Material 3 Expressive, hand-written in `src/app/globals.css` with no UI library. Color roles are generated from a seed color with `@material/material-color-utilities` (`src/lib/theme.ts`) and emitted by the root layout from the `ruthless-theme` cookie, so Settings > Appearance can change light, dark or system, the palette style and the seed color, per browser, with no flash on load. Roboto Flex (weight and width axes) is self-hosted through `@fontsource-variable/roboto-flex`. Shared pieces: `controls.tsx` (button group, switch row, `FilterBar` and `SearchField`: the box of filters on Logs and on the Policy app list), `(panel)/data-table.tsx` (the list table of the app list and Logs: sticky header, draggable columns, cards on a narrow screen), `toast.tsx`, `confirm-dialog.tsx`, `icons.tsx`, `avatar.tsx` (lobed shapes), `app-icon.tsx` (each app morphs into its own outline on hover, made from its package name in `src/lib/app-shape.ts`) and `(panel)/page-hero.tsx`. The animated shapes behind each header (gear for Settings, house for Home, shield and padlock for Policy, document and clock for Logs, the User's own avatar shape on their page) are made in `src/lib/hero-shapes.ts` and drawn by `hero-blobs.tsx`; the device icons are Tabler's `device-mobile`, `device-ipad-horizontal`, `device-laptop` and `device-desktop`. The browser tab icon is the red R in `src/app/icon.png` and `src/app/favicon.ico` (cut out of the supplied image, transparent background); the panel itself has no logo, and Log out is in Settings. Display preferences (`ruthless-prefs` cookie, for example show package names, off by default) are in Settings too.

## Environment

| Variable | Meaning |
|---|---|
| `RUTHLESS_DB_PATH` | SQLite file. Default `./data/ruthless.db` (`/data/ruthless.db` in the image). |
| `RUTHLESS_LOG_RETENTION_DAYS` | How long log entries are kept. Default 90. Tamper entries and flagged entries are kept 365 days or this, whichever is longer. Cleanup runs at start and then daily. |
| `RUTHLESS_DOCK_PATH` | The Dock bundle the Server hands out. Default `dock/dock.mjs` (where the Docker build puts it), else `../dock/dist/dock.mjs` (where `npm run build` in `dock/` writes it). |
| `RUTHLESS_ADMIN_RESET` | Any value. Clears the admin password and sessions once per distinct value, which brings back `/setup` with a new code in the log. Remove it after setting a new password. |

## Database

Drizzle with better-sqlite3. After editing `src/db/schema.ts`, run `npm run db:generate` and commit the new file in `drizzle/`. Migrations apply at startup.

## API

`dev` and `start` run `live-server.js`, a small wrapper that serves Next from a plain HTTP server so the live channel (a WebSocket) can be handled. Next's own `next dev` and `next start` do not serve it.

Device endpoints (the Guard protocol, from `schema/openapi.yaml`), authenticated with the per-device bearer token:

- `POST /v1/pair`: answers with the device token and `serverKey`, the Server's public key.
- **Default Server URL:** while no address was ever saved, the panel offers the address it is open on (`POST /api/admin/settings/server-url/default`). It is saved only if it is not localhost and answers `/v1/hello` as this Server; a list that was cleared stays cleared.
- **A device paired without a Dock:** its heartbeat carries the hardware serial and what the Guard lacks (`missing`). When a Dock sees that serial, the Server queues `tune_guard` (`src/lib/dock-tune.ts`, `schema/RULES.md`).
- `GET /v1/hello`: public. `{serverKey, version}`. **Server identity** (`schema/IDENTITY.md`): the Server holds an ECDSA P-256 key pair (made at first start, kept in the `settings` table as `server_key_private` and `server_key_public`, `src/lib/server-key.ts`). A request that carries `X-Ruthless-Nonce` is answered with `X-Ruthless-Signature` over the nonce, the status and the body (`src/lib/signed.ts` wraps every `/v1/pair`, `/v1/policy`, `/v1/logs`, `/v1/commands/ack`, `/v1/device/*` and `/v1/hello` handler), and the live channel's frames are signed the same way (`<signature>\n<json>`) when the upgrade request carried a nonce. A Guard that holds the key (it pinned it at pairing) checks `/v1/hello` before it sends a token, and every answer after. Requests without a nonce are answered as before, so older Guards and Docks work. The key travels in the pairing QR code (`key`), the setup wizard extras and the Dock commands (`serverKey`). `GET`/`PUT /api/admin/settings/server-url` read and save the address list (`serverUrls`, in the order a Guard tries them; the first is `serverUrl`) and return the key. `POST /api/admin/settings/server-url/check` (body `{serverUrl}`) is the panel's Check button: the Server asks that address for `/v1/hello` (5 second limit, redirects not followed) and answers `{result: "ok", ms}` when the answer is signed with its own key, `other_server`, `bad_answer` (with `status`) or `unreachable` (with a `reason`). It shows what the Server can reach, not what a tablet on another network can (`src/lib/server-check.ts`).
- `GET /v1/guard.apk`: the Guard APK, public (an unpaired device has no token). The file is `server/apk/ruthless-guard.apk`. It is not in git: it is a GitHub Release asset, pinned by `server/apk/guard.json` (build code, SHA-256, URL), and the Docker build downloads and checks it (`server/scripts/fetch-guard-apk.mjs`). For `npm run dev`, run `node scripts/fetch-guard-apk.mjs` once, or point `RUTHLESS_APK_PATH` at your own build. `RUTHLESS_APK_PATH` overrides the path. The panel's pairing dialog shows a QR code that links to it.
- `PUT /v1/device/capabilities`
- `PUT /v1/device/apps`: replaces the apps this device reported (id, label, launchable, system, installedAt). The panel uses them for names and pickers.
- `GET /v1/policy`
- `PUT /v1/device/timers`: the day's usage per app and the running timed grants. The answer holds what the User's other devices used on the same day, for shared daily limits (`src/lib/timers.ts`).
- `POST /v1/device/screenshot?commandId=`: the JPEG a `screenshot` command asked for. Held in memory for a minute for the panel and never stored (`src/lib/live-tools.ts`).
- Panel side, one request each, all refused for a device with no live connection (a live action is not worth queueing): `POST /api/admin/devices/:id/screenshot` (answers the JPEG), `/current-app` (`{app, label, screenOn}`) and `/find-it` (`?seconds=1..120`, `?stop=1`). Each sends the command and waits up to 12 s (8 s for the other two) for the ack.
- `GET /api/admin/events`: server-sent events for the panel, a `changed` event whenever something it shows changed (a heartbeat reading, a Dock report, a device or Dock connecting or leaving). Open pages read their data again at once (`src/lib/panel-events.ts`, `auto-refresh.tsx`). A heartbeat whose charging state changed also sends `{"type":"scan"}` to every online Dock over `/v1/dock/live`.
- `GET /v1/live`: WebSocket. The server sends queued commands as `{"type":"command","command":{...}}`, and the Guard answers with `{"type":"ack","ack":{...}}`. Saving a policy or PIN queues `sync_policy` for the User's online devices; the Guard then pulls `/v1/policy`. Offline devices get none and pull when they connect. `POST /v1/commands/ack` is the fallback for acks (`src/lib/commands.ts`). Pings every 30 seconds (`src/lib/live.ts`). The Guard's 5 minute pull stays as the fallback.
- `POST /v1/dock/pair`, `PUT /v1/dock/status`, `GET /v1/dock/live` (WebSocket), `POST /v1/dock/commands/ack`: the Dock protocol (`src/lib/docks.ts`, `dock-live.ts`, `dock-setup.ts`). A Dock pairs with a one-time code (12 characters, valid 10 minutes, single use; 10 wrong codes in 10 minutes lock pairing for everyone for a while) and then holds its own revocable token, kept hashed in `tokens` beside the devices' (kinds `dock_pairing` and `dock`). A device token does not work on these endpoints and a Dock token does not work on the others. It reports its version and the devices its adb sees (`DockTablet`); the Server decides what each needs (`src/lib/dock-need.ts`: `new`, `reprovision`, `accounts`, `allow`, `no_debugging`, `adb_blocked`, `foreign_owner`, `set_up`, `busy`, `offline`). The command queue is the devices' one, with a `dock_id` instead of a `device_id`; the Dock commands are `setup_tablet`, `install_guard`, `pair_tablet`, `uninstall_guard`, `rotate_token`, `type_password`, `update_guard_adb`, `update_dock` and `uninstall_dock`. The panel's `POST /api/admin/docks/:id/update` and `/remove` send the last two (`src/lib/dock-update.ts`, `dock-removal.ts`); a sweep sends `update_dock` to online Docks that are behind, and a Dock asked to remove itself that never comes back is forgotten after 24 hours.
- **Agent updates** (`src/lib/apk-version.ts`, `guard-build.ts`, `guard-update.ts`): the Server reads the hosted APK's `versionCode` straight out of the zip (the binary manifest), cached by file size and time, and `bootstrap.ts` runs `queueGuardUpdates` every minute: an online device reporting an older version gets `update_guard` (`version`, `sha256`, `bytes`), an offline or refusing one that a Dock (version 35 or newer) sees docked gets `update_guard_adb` for the Dock. Not sent twice within an hour, three tries per version, and a pending command stops another. `POST /api/admin/devices/{id}/update` sends it at once to one online device (409 `offline`, `up_to_date` or `no_apk` otherwise). The panel marks a device whose version is below the APK's "Out of date" and shows an Update button for an online one. An update does not work from a Guard older than version 35: it does not know `update_guard`, so the Dock fallback (or `adb install -r` by hand) is the way off it.
- `GET /v1/dock/dock.mjs`, `GET /v1/dock/run.sh`, `GET /v1/dock/install.sh`: public, like the APK. `dock.mjs` is the bundle; the two scripts are what the panel's commands run, with the Server URL (from Settings, not from the request) and the bundle's SHA-256 written in (`src/lib/dock-files.ts`). They answer 409 until the Server URL is set.
- `GET /v1/dock/drivers` and `/v1/dock/drivers/{id}`: public. The Dock's drivers, each with how to recognise its devices and its SHA-256; a Dock downloads one only for a device that needs it (`src/lib/dock-drivers.ts`, `dock/README.md`).
- `GET /d/{code}`: the one-time Dock setup link, public (the code in it is the secret). `curl` gets a script; a browser is sent to `/dock-setup/{code}`, a page with the command and a Copy button.
- `POST /v1/logs`: stores uploaded log entries and checks the hash chain (`src/lib/logs.ts`, rules in `schema/LOGS.md`). Gaps and breaks are stored and flagged, never rejected.

Admin endpoints under `/api/admin`, authenticated by session cookie (panel) or `Authorization: Bearer` (Admin app). They are not part of the Guard protocol:

- `GET /status`, `POST /setup`, `POST /login`, `POST /logout`
- `GET`, `POST /users`; `GET /users/{id}` (includes the merged policy); `POST /users/{id}/pairing-tokens` (optional body `deviceName` and `deviceIcon`: `phone`, `tablet`, `laptop` or `desktop`; the device that pairs gets them, with `tablet` as the default icon)
- `PUT`, `DELETE /policy/shared/pin` and `/policy/users/{id}/pin` (body `{pin}` for PUT): set or clear only the PIN. Clearing a User's PIN makes their devices use the shared one
- `POST /devices/{id}/forget`: "Remove now" for a device whose removal is pending; it is forgotten at once
- `GET /devices`
- `GET /docks`: the paired Docks with online state and the devices each sees. `POST /docks/codes` makes a one-time Dock code and what carries it: the commands `run` and `install` (Linux) and `macRun` (macOS), and `link`, the short setup link (409 until the Server URL is set). `DELETE /docks/{id}` revokes a Dock and drops its connection. `GET /docks/{id}/commands`: its commands and their results. `POST /docks/{id}/tablets/{serial}/install` queues `install_guard` (the Guard goes on and becomes Device Owner, unpaired) and `POST .../pair` (body `{userId, deviceName, deviceIcon?}`) queues `pair_tablet` for a device that has the Guard and is not linked to a device yet. `POST /docks/{id}/tablets/{serial}/setup` (body `{userId}` or `{newUserName}`, `deviceName`, optional `deviceIcon` and `replaceDeviceIds`, the User's devices to remove once the new one has paired) queues `setup_tablet` for the Dock that sees the device and answers `{commandId, userId}`; the plain pairing token inside the command is removed once the Dock has answered it
- `GET /users/{id}/timers`: usage today per app and running grants, as the devices last reported; `POST /users/{id}/grants` (body `{action: start|extend|revoke, app, minutes}`) queues `grant_app`, `extend_grant` or `revoke_grant` for each of the User's devices that report `timed_grants`
- `POST /users/{id}/timeout` and `POST /devices/{id}/timeout` (body `{action: start|extend|end, minutes}`): locks all of the User's devices or one. A start without `minutes` lasts until it is ended; 409 `no_capable_device` when none can do it (`src/lib/timeouts.ts`)
- `GET /users/{id}/usage`: time used per app for every day since the first report; `?day=YYYY-MM-DD` answers that day hour by hour. Built from the `app_usage` log entries (`src/lib/usage-history.ts`)
- `GET /apps?userId=`: apps reported by the User's devices (all devices without `userId`), by name
- `GET /logs?userId=&deviceId=&type=&q=&since=&before=&limit=`: entries newest first, plus the chain flags
- `GET`, `PUT /policy/shared`; `GET`, `PUT /policy/users/{id}` (a PUT replaces the whole document; the server assigns `version`)

`GET /api/health` needs no auth and reports the repo version.

The merge rules in `src/lib/merge.ts` implement `schema/MERGE.md`.
