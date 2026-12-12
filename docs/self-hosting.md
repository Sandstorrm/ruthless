# Running your own Ruthless Server

The Server is one container: the admin panel, the API the devices talk to, the Guard app they install and the Dock program. It keeps everything in one SQLite file in `/data`.

## Start it

You need Docker with Compose, on a machine that is on all the time and that your devices can reach (a home server, a NAS, a Raspberry Pi; the image is built for amd64 and arm64).

Save `compose.yaml` from this repository on that machine, then:

```bash
docker compose up -d
docker compose logs ruthless
```

The log has a line like `No admin password set. Open /setup and enter this one-time setup code: XXXX-XXXX`. Open `http://<the machine's address>:5377/setup`, enter the code and choose the admin password. The setup page then switches itself off for good.

The data lives in a Docker volume. A folder on the host works too (`- ./data:/data`); the container makes it writable for the Server when it starts, so it doesn't need `chown`.

To use another port, change the left number in `compose.yaml` (for example `"8080:5377"`) or in the `-p` option of `docker run`. The right number stays 5377.

## Tell it where it lives

Settings > Server > **Server addresses** are the addresses the devices and Docks use to reach this Server, for example `http://192.168.1.10:5377`. Use the machine's fixed LAN address (give it a static lease on your router) or a domain name. It must not be `localhost`: a device would look at itself. Until one is set, the pairing QR codes and the Dock commands are not offered. The first address is the Server URL the Dock and the QR codes use. A tablet tries the addresses in order and uses the first that answers, so put the one on your home network first and a public `https://` address (see below) after it, and a tablet works at home and away.

A tablet also checks that it is talking to *your* Server before it sends a token. The Server has a signing key; a tablet keeps the key from pairing and refuses anything not signed with it, so another machine that answers at the same address (a hotspot, a coffee shop network) cannot collect a token or change a tablet's rules. A plain `http://` address is safe from that, but its traffic is readable on the network it crosses; use `https://` for any address a tablet reaches over the internet. Back up the database, since the key lives in it: a Server with a new, empty database has a new key, and tablets paired to the old one will not trust it. Also set the **time zone** in the same place; the container runs in UTC, and docking deadlines are read in this zone.

If you put a reverse proxy in front, it must pass WebSocket upgrades (`/v1/live`, `/v1/dock/live`).

## Add a Dock and devices

Settings > Docks > **Add a Dock** shows a command to run on a computer with your Android tablets plugged in over USB. The Dock sets each one up (installs the Guard, makes it Device Owner) and keeps them in order. See `dock/README.md`. The Guard comes from this Server (`/v1/guard.apk`).

## The Guard app is signed by the project

The Guard in the image is a release build signed with the project's release key (certificate SHA-256 `37:0B:E1:17:5F:46:C3:9F:9F:40:A5:6B:85:F3:DA:3D:7C:1D:77:78:84:9E:F9:49:2B:96:40:A9:14:4D:FE:9B`). It is Device Owner on an Android device, with a lot of power, so you are trusting that key. Android only updates an app with a build signed by the same key, so a device follows the images you pull: when you update the container, devices that are online update their Guard by themselves (docked ones over the Dock when the Guard cannot be reached).

## Update

```bash
docker compose pull
docker compose up -d
```

Database changes apply at start. Pin a release with an image tag (`:1`) to move only when you choose.

## Back up

Everything is in the `ruthless-data` volume (`ruthless.db`, plus its `-wal` file while running). Copy the volume while the container is stopped, or take a consistent copy while it runs:

```bash
docker compose exec -w /app ruthless node -e "const D=require('better-sqlite3');new D('/data/ruthless.db',{readonly:true}).backup('/data/backup.db').then(()=>console.log('ok'))"
docker compose cp ruthless:/data/backup.db ./ruthless-backup.db
docker compose exec ruthless rm /data/backup.db
```

There is no automatic backup yet.

## Without Compose

The same thing as one command (also in the README), and the other tasks with plain `docker`:

```bash
docker run -d --name ruthless --restart unless-stopped -p 5377:5377 -v ruthless-data:/data ghcr.io/sandstorrm/ruthless:latest
docker logs ruthless
```

To update, pull the image, remove the container and run the command above again (the data stays in the `ruthless-data` volume):

```bash
docker pull ghcr.io/sandstorrm/ruthless:latest
docker stop ruthless && docker rm ruthless
```

To back up, use the same commands as above with `docker exec -w /app ruthless ...`, `docker cp ruthless:/data/backup.db ./ruthless-backup.db` and `docker exec ruthless rm /data/backup.db`. For a forgotten admin password, run the container again with `-e RUTHLESS_ADMIN_RESET=<any new value>` added, and take the new setup code from `docker logs ruthless`.

## Forgot the admin password

Add `RUTHLESS_ADMIN_RESET` with any new value under the service in `compose.yaml`, run `docker compose up -d`, and use the new setup code in the log. Remove the variable afterwards.

```yaml
    environment:
      RUTHLESS_ADMIN_RESET: "2026-01-01"
```

## Other settings

`PORT` (default 5377) is the port the Server listens on inside the container. Changing it is rarely needed, since only the left number of the mapping decides what you type in the browser; if you do, change both numbers of the mapping to match.

`RUTHLESS_LOG_RETENTION_DAYS` (default 90) is how long log entries are kept. Tamper entries are kept for 365 days or this, whichever is longer. Set it the same way, under `environment:`.

## Tags

| Tag | Meaning |
|---|---|
| `latest`, `1` | The release (`1` is release 1). |
| `edge` | The newest build from `main`, possibly after the last release. |
| `1-79` | One exact build (release 1, build code 79), for pinning. |
