# Private messenger

A messenger for a circle of people who know each other. Chats, calls, files, games, a vault and an assistant that runs on the phone. One person runs the server, which is a single program. There is no phone number, no advert, no tracking and no monthly cost.

The product name, application id, link scheme and version are set in [brand.properties](brand.properties) and nowhere else.

## Start

**Use it:** follow the [deployment guide](docs/DEPLOYMENT_GUIDE.md). It takes you from nothing to the first message.

**Work on it:** one command checks the tools, runs all tests and builds the app.

| | |
|---|---|
| Windows | `powershell -ExecutionPolicy Bypass -File scripts\setup.ps1` |
| Linux, macOS | `sh scripts/setup.sh` |

## Parts

| Folder | What |
|---|---|
| `android/core` | engine: encryption, database, delivery, files, groups, backup, vault |
| `android/app` | screens, calls, games, assistant |
| `server` | the relay: passes on encrypted messages, helps calls connect, referees games |
| `site` | website |
| `deploy` | installers for Windows and Linux, Docker |
| `scripts` | setup, builds, licence list |

## What the server can and cannot see

It cannot read messages, files, names of groups, profile pictures or calls. It can see which account sends to which, when, how much, and from which internet address. It can see the moves in games, because it rolls the dice and shuffles the cards. Details: [threat model](docs/THREAT_MODEL.md).

The encryption is Signal's own library. The app as a whole has **not** had an outside security audit.

## Documents

| | |
|---|---|
| [CHECKLIST](docs/CHECKLIST.md) | what is finished, what is not, known faults, test results |
| [PRODUCT_SPECIFICATION](docs/PRODUCT_SPECIFICATION.md) | what it does and does not do |
| [ARCHITECTURE](docs/ARCHITECTURE.md) | how the parts work together |
| [TECHNOLOGY_SELECTION](docs/TECHNOLOGY_SELECTION.md) | which tools, and what else was looked at |
| [DECISIONS](docs/DECISIONS.md) | what was decided and what it costs |
| [SECURITY_ARCHITECTURE](docs/SECURITY_ARCHITECTURE.md) | keys, encryption, storage, recovery |
| [THREAT_MODEL](docs/THREAT_MODEL.md) | who could attack, what holds, what does not |
| [DATABASE_SCHEMA](docs/DATABASE_SCHEMA.md) | tables on the phone and on the server |
| [API_CONTRACTS](docs/API_CONTRACTS.md) | what app and server say to each other |
| [GAMES_PROTOCOL](docs/GAMES_PROTOCOL.md) | rules and messages of the games |
| [INFRASTRUCTURE](docs/INFRASTRUCTURE.md) | where it runs, ports, storage |
| [DEPLOYMENT_GUIDE](docs/DEPLOYMENT_GUIDE.md) | installing, updating, moving, when it does not work |
| [DEVELOPMENT_SETUP](docs/DEVELOPMENT_SETUP.md) | building and testing |
| [TESTING_STRATEGY](docs/TESTING_STRATEGY.md) | what is tested and where |
| [COST_AND_MAINTENANCE](docs/COST_AND_MAINTENANCE.md) | every outside dependency and its cost |
| [DEPENDENCY_LICENSES](docs/DEPENDENCY_LICENSES.md) | every library and its licence |
| [IMPLEMENTATION_ROADMAP](docs/IMPLEMENTATION_ROADMAP.md) | phases, later ideas |
| [CHANGELOG](docs/CHANGELOG.md) | versions |

## Licence

AGPL-3.0, because the encryption library is. Whoever is given the app may ask for its source.
