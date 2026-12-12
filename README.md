# Ruthless

Screen time for a family's devices, from one place. You decide which apps work and when. A PIN keeps the rules in place, and every change is logged.

Every device runs a small app, the Guard, that talks to the Server over one open API. The Guard for Android is built; any other platform needs only its own Guard.

![Home: every User, their devices, and which are online or docked](docs/images/home.png)

## What it does

- **Apps.** Allow or block each app, for everyone or for one child.
- **Time.** Daily limits and schedules, and extra time you can give with a tap.
- **Docking.** A device has to be on the dock by bedtime, or it loses time the next day.
- **Always on.** The rules live on the device, so they hold when the Wi-Fi or the Server is down.
- **Logs you can trust.** Every event is chained, so a gap or an edit shows.

![A User: their devices, timers and overrides](docs/images/user.png)

![The shared policy: modes, rules and every app's access](docs/images/policy.png)

![Logs: everything the tablets report](docs/images/logs.png)

## Run it

Save this as `compose.yaml` on a machine that stays on, then run `docker compose up -d`:

```yaml
services:
  ruthless:
    image: ghcr.io/sandstorrm/ruthless:latest
    restart: unless-stopped
    ports:
      - "5377:5377"
    volumes:
      - ruthless-data:/data

volumes:
  ruthless-data:
```

Or without Compose:

```bash
docker run -d --name ruthless --restart unless-stopped \
  -p 5377:5377 -v ruthless-data:/data \
  ghcr.io/sandstorrm/ruthless:latest
```

Then open the Server on port 5377 and follow [docs/self-hosting.md](docs/self-hosting.md). The image is `ghcr.io/sandstorrm/ruthless`, for amd64 and arm64.

## The parts

- **Server** (`server/`): the admin panel and the API, with SQLite. One Docker image.
- **Guard**: the app on each device that enforces the rules. The Android one is in `android/guard/` and runs as Device Owner. Another platform adds its own Guard against the same API.
- **Admin app** (`android/admin/`): the panel as an Android app, with alerts.
- **Dock** (`dock/`): a small program on a computer with USB access to Android tablets. It sets them up and sees when they are docked.

The API between them is `schema/openapi.yaml`. To build them, see [server](server/README.md), [dock](dock/README.md) and [android](android/README.md).

## Licence

[FSL-1.1-ALv2](LICENSE). Use it, change it and run it for yourself or your family. You can't offer it to others as a competing product or service. Each release becomes Apache-2.0 two years after it is published.

## Contributing

Open an issue to talk about a change first. Code contributions will need a contributor agreement, which isn't set up yet.
