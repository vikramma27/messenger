# Wagtongue

A private messenger for people who know each other. Chats, calls, files, games, a vault and an assistant that runs on the phone. Nobody hosts a server: the app talks to one small service on Cloudflare's free plan, which the Maintainer deploys once. There is no phone number, no e-mail, no password, no advert and no tracking. It costs nothing, and on the free plan the limits stop the service until 00:00 UTC instead of charging anybody.

**Website: https://vikramma27.github.io/wagtongue-app/**

The product name (Wagtongue), application id, link scheme, version and the service address are set in [brand.properties](brand.properties) and nowhere else.

## Start

**Use it:** install the app, choose a name and a handle, you are in. Friends are added with an invitation link or a QR code. See the [deployment guide](docs/DEPLOYMENT_GUIDE.md).

**Run the service (Maintainer):** make a free Cloudflare account, put one token into GitHub, run one workflow. Steps in the same guide.

**Work on it:** one command checks the tools, runs all tests and builds the app. It needs Node 22 or newer, JDK 21 and the Android SDK.

| | |
|---|---|
| Windows | `powershell -ExecutionPolicy Bypass -File scripts\setup.ps1` |
| Linux, macOS | `sh scripts/setup.sh` |

## Parts

| Folder | What |
|---|---|
| `android/core` | engine: encryption, database, delivery, files, groups, backup, vault, scheduled messages |
| `android/app` | screens, calls, games, assistant, maps, background work |
| `cloud` | the service (TypeScript, Cloudflare Workers and Durable Objects): passes on encrypted messages, helps calls connect, referees games |
| `site` | [website](https://vikramma27.github.io/wagtongue-app/); `python scripts/site.py --repo vikramma27/wagtongue-app` builds it, the repository `wagtongue-app` publishes it |
| `scripts` | setup, icons, sounds, design tokens, licence list |
| `.github/workflows` | `build.yml` tests and builds, `service.yml` tests and deploys the service |

## What the service and others can see

The service cannot read messages, files, names of groups, profile pictures or calls. It can see which account sends to which, when, how much, and from which internet address. It can see the moves in games, because it rolls the dice and shuffles the cards. Cloudflare, which runs it, sees the same metadata. If "Maps" is on, OpenStreetMap sees the map area and the phone's internet address. Details: [threat model](docs/THREAT_MODEL.md).

The encryption is Signal's own library. The app as a whole has **not** had an outside security audit.

## Documents

| | |
|---|---|
| [CHECKLIST](docs/CHECKLIST.md) | what is finished, what is not, known faults, test status |
| [PRODUCT_SPECIFICATION](docs/PRODUCT_SPECIFICATION.md) | what it does and does not do |
| [ARCHITECTURE](docs/ARCHITECTURE.md) | how the parts work together |
| [TECHNOLOGY_SELECTION](docs/TECHNOLOGY_SELECTION.md) | which tools, and what else was looked at |
| [DECISIONS](docs/DECISIONS.md) | what was decided and what it costs |
| [SECURITY_ARCHITECTURE](docs/SECURITY_ARCHITECTURE.md) | keys, encryption, storage, recovery |
| [THREAT_MODEL](docs/THREAT_MODEL.md) | who could attack, what holds, what does not |
| [DATABASE_SCHEMA](docs/DATABASE_SCHEMA.md) | tables on the phone and in the service |
| [API_CONTRACTS](docs/API_CONTRACTS.md) | what app and service say to each other |
| [GAMES_PROTOCOL](docs/GAMES_PROTOCOL.md) | rules and messages of the games |
| [INFRASTRUCTURE](docs/INFRASTRUCTURE.md) | where it runs, limits, storage |
| [DEPLOYMENT_GUIDE](docs/DEPLOYMENT_GUIDE.md) | installing, running the service, updating, when a limit is reached |
| [DEVELOPMENT_SETUP](docs/DEVELOPMENT_SETUP.md) | building and testing |
| [TESTING_STRATEGY](docs/TESTING_STRATEGY.md) | what is tested and where |
| [COST_AND_MAINTENANCE](docs/COST_AND_MAINTENANCE.md) | every outside dependency and its cost |
| [DEPENDENCY_LICENSES](docs/DEPENDENCY_LICENSES.md) | every library and its licence |
| [IMPLEMENTATION_ROADMAP](docs/IMPLEMENTATION_ROADMAP.md) | phases, later ideas |
| [CHANGELOG](docs/CHANGELOG.md) | versions |
| [cloud/README](cloud/README.md) | the service in detail: costs per action, capacity, settings |
| [Design: Loom](docs/design/v2/DESIGN.md) | the current visual language; the first design, [Still water](docs/design/DESIGN.md), is replaced |

## Licence

[AGPL-3.0](LICENSE), because the encryption library is. Whoever is given the app may ask for its source.
