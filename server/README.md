# server

Next.js (App Router) server and Admin panel, with SQLite. Deployment is in `DEPLOY.md`.

## Develop

Needs Node 22 or newer.

```bash
cd server
npm install
npm run dev        # http://localhost:3000, database in server/data/ruthless.db
npm run build && npm start   # production mode, same server as the Docker image
npm test
npm run typecheck
```

On first start with no admin password, the log prints a one-time setup code. Open `/setup`, enter it, and choose the password.

## Admin panel

Part of the Next.js app, behind the admin login. Pages: Home (`/`), shared policy (`/policy`), a User and their policy (`/users/{id}`), Logs (`/logs`) and Settings (`/settings`: appearance and log out). The offline PIN is a row in the policy settings card on the shared policy page (everyone) and on each User's page (their override); Change opens a dialog. "Package names" is a switch in the policy editor. Pages read the database directly; the buttons call the `/api/admin` endpoints below. Policy editors only touch the fields they show, and send back the rest of the document unchanged.

The look is Material 3 Expressive, hand-written in `src/app/globals.css` with no UI library. Color roles are generated from a seed color with `@material/material-color-utilities` (`src/lib/theme.ts`) and emitted by the root layout from the `ruthless-theme` cookie, so Settings > Appearance can change light, dark or system, the palette style and the seed color, per browser, with no flash on load. Roboto Flex (weight and width axes) is self-hosted through `@fontsource-variable/roboto-flex`. Shared pieces: `controls.tsx` (button group, switch row), `toast.tsx`, `confirm-dialog.tsx`, `icons.tsx`, `avatar.tsx` (lobed shapes), `app-icon.tsx` (each app morphs into its own outline on hover, made from its package name in `src/lib/app-shape.ts`) and `(panel)/page-hero.tsx`. The animated shapes behind each header (gear for Settings, house for Home, shield and padlock for Policy, document and clock for Logs, the User's own avatar shape on their page) are made in `src/lib/hero-shapes.ts` and drawn by `hero-blobs.tsx`; the device icons are Tabler's `device-mobile`, `device-ipad-horizontal`, `device-laptop` and `device-desktop`. The browser tab icon is `src/app/icon.svg`; the panel itself has no logo, and Log out is in Settings. Display preferences (`ruthless-prefs` cookie, for example show package names, off by default) are in Settings too.

## Environment

| Variable | Meaning |
|---|---|
| `RUTHLESS_DB_PATH` | SQLite file. Default `./data/ruthless.db` (`/data/ruthless.db` in the image). |
| `RUTHLESS_LOG_RETENTION_DAYS` | How long log entries are kept. Default 90. Tamper entries and flagged entries are kept 365 days or this, whichever is longer. Cleanup runs at start and then daily. |
| `RUTHLESS_ADMIN_RESET` | Any value. Clears the admin password and sessions once per distinct value, which brings back `/setup` with a new code in the log. Remove it after setting a new password. |

## Database

Drizzle with better-sqlite3. After editing `src/db/schema.ts`, run `npm run db:generate` and commit the new file in `drizzle/`. Migrations apply at startup.

## API

`dev` and `start` run `live-server.js`, a small wrapper that serves Next from a plain HTTP server so the live channel (a WebSocket) can be handled. Next's own `next dev` and `next start` do not serve it.

Device endpoints (the Guard protocol, from `schema/openapi.yaml`), authenticated with the per-device bearer token:

- `POST /v1/pair`
- `GET /v1/guard.apk`: the Guard APK, public (an unpaired tablet has no token). The file is `server/apk/ruthless-guard.apk`, built on the dev machine and committed, so it ships with every deploy. `RUTHLESS_APK_PATH` overrides the path. The panel's pairing dialog shows a QR code that links to it.
- `PUT /v1/device/capabilities`
- `PUT /v1/device/apps`: replaces the apps this device reported (id, label, launchable, system). The panel uses them for names and pickers.
- `GET /v1/policy`
- `PUT /v1/device/timers`: the day's usage per app and the running timed grants. The answer holds what the User's other devices used on the same day, for shared daily limits (`src/lib/timers.ts`).
- `GET /v1/live`: WebSocket. The server sends queued commands as `{"type":"command","command":{...}}`, and the Guard answers with `{"type":"ack","ack":{...}}`. Saving a policy or PIN queues `sync_policy` for the User's online devices; the Guard then pulls `/v1/policy`. Offline devices get none and pull when they connect. `POST /v1/commands/ack` is the fallback for acks (`src/lib/commands.ts`). Pings every 30 seconds (`src/lib/live.ts`). The Guard's 5 minute pull stays as the fallback.
- `POST /v1/logs`: stores uploaded log entries and checks the hash chain (`src/lib/logs.ts`, rules in `schema/LOGS.md`). Gaps and breaks are stored and flagged, never rejected.

Admin endpoints under `/api/admin`, authenticated by session cookie (panel) or `Authorization: Bearer` (Admin app). They are not part of the Guard protocol:

- `GET /status`, `POST /setup`, `POST /login`, `POST /logout`
- `GET`, `POST /users`; `GET /users/{id}` (includes the merged policy); `POST /users/{id}/pairing-tokens` (optional body `deviceName` and `deviceIcon`: `phone`, `tablet`, `laptop` or `desktop`; the device that pairs gets them, with `tablet` as the default icon)
- `PUT`, `DELETE /policy/shared/pin` and `/policy/users/{id}/pin` (body `{pin}` for PUT): set or clear only the PIN. Clearing a User's PIN makes their devices use the shared one
- `POST /devices/{id}/forget`: "Remove now" for a device whose removal is pending; it is forgotten at once
- `GET /devices`
- `GET /users/{id}/timers`: usage today per app and running grants, as the devices last reported; `POST /users/{id}/grants` (body `{action: start|extend|revoke, app, minutes}`) queues `grant_app`, `extend_grant` or `revoke_grant` for each of the User's devices that report `timed_grants`
- `GET /apps?userId=`: apps reported by the User's devices (all devices without `userId`), by name
- `GET /logs?userId=&deviceId=&type=&q=&since=&before=&limit=`: entries newest first, plus the chain flags
- `GET`, `PUT /policy/shared`; `GET`, `PUT /policy/users/{id}` (a PUT replaces the whole document; the server assigns `version`)

`GET /api/health` needs no auth and reports the repo version.

The merge rules in `src/lib/merge.ts` implement `schema/MERGE.md`.
