# Ruthless

Screen time for a small fleet of Android tablets. You decide which apps work and when. A PIN keeps the rules in place, and every change is logged.

![Home: every User, their tablets, and which are online or docked](docs/images/home.png)

## What it does

- **Apps.** Allow or block each app, for everyone or for one child.
- **Time.** Daily limits and schedules, and extra time you can give with a tap.
- **Docking.** A tablet has to be on the dock by bedtime, or it loses time the next day.
- **Always on.** The rules live on the tablet, so they hold when the Wi-Fi or the Server is down.
- **Logs you can trust.** Every event is chained, so a gap or an edit shows.

![A User: their tablets, timers and overrides](docs/images/user.png)

![The shared policy: modes, rules and every app's access](docs/images/policy.png)

![Logs: everything the tablets report](docs/images/logs.png)

## Run it

```bash
docker compose up -d
```

Then open the Server on port 3000 and follow [docs/self-hosting.md](docs/self-hosting.md). The image is `ghcr.io/sandstorrm/ruthless`, for amd64 and arm64.

## The parts

- **Server** (`server/`): the admin panel and the API, with SQLite. One Docker image.
- **Guard** (`android/guard/`): the app on each tablet. It runs as Device Owner and enforces the rules.
- **Admin app** (`android/admin/`): the panel as an Android app, with alerts.
- **Dock** (`dock/`): a small program on a computer with USB access to the tablets. It sets them up and sees when they are docked.

The protocol between them is `schema/openapi.yaml`. To build them, see [server](server/README.md), [dock](dock/README.md) and [android](android/README.md).

## Licence

[FSL-1.1-ALv2](LICENSE). Use it, change it and run it for yourself or your family. You can't offer it to others as a competing product or service. Each release becomes Apache-2.0 two years after it is published.

## Contributing

Open an issue to talk about a change first. Code contributions will need a contributor agreement, which isn't set up yet.
