# Deploying to Dokploy

For a plain Docker or Compose setup with the published image, see `docs/self-hosting.md`. This page is the Dokploy build from the repo.

One Dokploy **Application** pointing at the repo. The build downloads the Guard APK from the GitHub Release that `server/apk/guard.json` pins, so the build host needs internet access and the repository has to be public (or the build needs a token to read the Release).

| Setting | Value |
|---|---|
| Provider | GitHub, `Sandstorrm/ruthless`, branch `main` |
| Build type | Dockerfile |
| Build path (context) | `/` (the repo root, so the build can read `schema/VERSION` and `dock/`) |
| Dockerfile path | `server/Dockerfile` |
| Docker context path | `.` (must be set: when empty, Dokploy uses the Dockerfile's folder, `server/`, as the context, and `COPY server`, `COPY dock` and `COPY schema/VERSION` fail) |
| Watch paths | `server/**`, `schema/**` and `dock/**` (so Android-only pushes do not redeploy; the Dock is built into the image) |
| Container port | `3000` |
| Volume | A **Volume Mount** (a named Docker volume), mount path `/data` |
| Environment | none required. Optional: `RUTHLESS_ADMIN_RESET` (see README) |

Use a named volume rather than a bind mount. The container runs as the unprivileged `node` user (uid 1000) and a fresh named volume inherits `/data` ownership from the image. A bind mount is owned by root and would need `chown 1000:1000` on the host directory.

Devices reach the server by its static local IP and the port you publish, for example `http://192.168.1.10:3000`. In Dokploy, publish the container port on the host (Advanced, Ports) or put a domain in front of it.

The container runs `live-server.js`, not Next's standalone `server.js`, so the live channel (`/v1/live`, a WebSocket) works. Nothing to configure: it listens on the same port. If a reverse proxy sits in front, it must pass WebSocket upgrades (Traefik in Dokploy does).

## First run

1. Deploy. Open the deployment logs and find the line `[ruthless] No admin password set. ... setup code: XXXX-XXXX`.
2. Open `http://<server>:<port>/setup`, enter the code and choose the admin password. The setup page is then disabled for good.
3. If you forget the password: set `RUTHLESS_ADMIN_RESET` to any new value (for example today's date), redeploy, and repeat step 1 and 2. Remove the variable afterwards.

## Health

`GET /api/health` returns `{"ok":true,"version":N}`. The image has a Docker `HEALTHCHECK` on it.

## Versioning

The number in `schema/VERSION` is baked into the build (`next.config.ts`). Bump it on every push, so Dokploy redeploys and the reported version moves.
