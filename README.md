# Ruthless

Device management for a small fleet of Android tablets, made for families. You decide which apps run and when, a PIN keeps the rules in force, and every change is logged.

It has four parts, all in this repository:

- **Server** (`server/`): the admin panel and the API the tablets talk to, with SQLite. One Docker image.
- **Guard** (`android/guard/`): the app on each tablet. It runs as Device Owner and enforces the rules, even when the Server is unreachable.
- **Admin app** (`android/admin/`): the panel as a native Android app, with alerts.
- **Dock** (`dock/`): a small program on any computer with ADB access to the tablets. It sets tablets up and sees when they are docked.

`schema/openapi.yaml` is the protocol between them. The guides for each part are in its folder.

## Run it yourself

```bash
docker compose up -d
```

The full guide, with setup, the Server URL, updates and backups, is in [docs/self-hosting.md](docs/self-hosting.md). The image is `ghcr.io/sandstorrm/ruthless`, for amd64 and arm64.

## Build it

- Server and Dock: Node.js 22 or newer, see [server/README.md](server/README.md) and [dock/README.md](dock/README.md).
- Android: [android/README.md](android/README.md).
- Regenerating the protocol types: [schema/README.md](schema/README.md).

## Licence

Ruthless is under the [Functional Source License, Version 1.1, ALv2 Future License](LICENSE) (FSL-1.1-ALv2).

You can use, copy, modify and redistribute it for any purpose except a **Competing Use**: offering it to others in a commercial product or service that substitutes for Ruthless or offers substantially similar functionality. Running it for yourself, your family or your organisation, studying it, and changing it for your own needs are all fine.

Each release becomes available under the Apache License 2.0 on the second anniversary of the day it was published. The name and logo are not licensed; see the Trademarks section of the licence.

## Contributing

Open an issue to talk about a change before you write it. Code contributions will need a contributor agreement, which is not set up yet.
