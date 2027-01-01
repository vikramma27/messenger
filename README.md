# Wagtongue

A private messenger for Android, for the people you know: chats, calls, files, games, a morning alarm between two people, a vault, and an assistant that runs on the phone.

**[Download the app](https://github.com/vikramma27/wagtongue-app/releases/latest/download/wagtongue.apk)** (Android 8 and newer, 64-bit ARM) · **[Website](https://vikramma27.github.io/wagtongue-app/)** · [What is new](docs/CHANGELOG.md) · [What is tested, and what is not](docs/CHECKLIST.md)

<p>
<picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/chats-dark.webp"><img src="site/shots/chats.webp" width="190" alt="The list of chats"></picture>
<picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/talk-dark.webp"><img src="site/shots/talk.webp" width="190" alt="A chat"></picture>
<picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/call-dark.webp"><img src="site/shots/call.webp" width="190" alt="A voice call"></picture>
<picture><source media="(prefers-color-scheme: dark)" srcset="site/shots/table-dark.webp"><img src="site/shots/table.webp" width="190" alt="The games"></picture>
</p>

No phone number needed, no e-mail, no password, no advert, no tracking, and no cost. Nobody hosts a server: the app talks to one small service on Cloudflare's free plan, which the Maintainer deploys once. When a free limit is reached the service stops until 00:00 UTC instead of charging anybody.

## What it does

| | |
|---|---|
| **Chats** | One to one and groups up to 100. Replies, reactions, editing, polls, events, stickers, drawings, disappearing messages, messages for later, search in all chats |
| **Files** | Up to 2 GB, in their own quality if wished. Above 100 MB they go straight from phone to phone |
| **Calls** | Voice up to 32 people, video up to 8, phone to phone. Texting and games during a call. Whoever is in a call can record it on their own phone (off as delivered), and the others are not told. Captions between two, made on the phone that reads |
| **Together** | Shared lists that become a journal, notes, reminders, and **waking each other up**: after a yes, the other phone rings by itself, also without the internet |
| **A listening room** | Two people hear the same sound files at the same moment, from one queue that both change, also beside a call |
| **SOS** | A tile, a widget or a held volume key sends words and place to up to five people. It does not replace 112 |
| **Between two people** | Good morning and good night by themselves once both want it, one touch for support, thank-you patches, "I answer later", a good time to call |
| **Games** | Hushword, Beadfall, Homeward, Shades, Rosewood, Hemline, Twofold: with friends, in a call, or against the computer. A word chain without a clock |
| **Worlds** | A sky to throw planets into, a small garden that lives by itself, an atlas of history on a turning earth, from 3000 BC to today, with journeys and thousands of finds, and sound as moving shapes |
| **Countdowns** | A cord with a knot for each day; each opens only on its day |
| **For oneself** | Notes, a vault with a PIN of its own, a step counter that sends nothing |
| **Assistant** | Sums up, translates between English, Tamil and Tanglish, writes down voice. It runs on the phone, and is off until switched on |
| **New versions** | The app finds, checks and installs its own new versions; each step can be switched off, and the chats stay |
| **Moving house** | Encrypted copy in a folder, in one's own Google Drive, at Blomp or over WebDAV; a second phone with a code |

The whole list, with what it does not do and why: [product specification](docs/PRODUCT_SPECIFICATION.md).

## How it works

```mermaid
flowchart LR
  A["Phone A<br/>keys, chats, files"] <-- "sealed messages" --> S["Service<br/>Cloudflare, free plan"]
  S <-- "sealed messages" --> B["Phone B<br/>keys, chats, files"]
  A <-. "calls and large files, encrypted, straight" .-> B
  G["Google"] -. "an empty signal: look for news" .-> B
```

The chats live on the phones. The service hands sealed envelopes on and forgets them when they have arrived. More: [architecture](docs/ARCHITECTURE.md), [security](docs/SECURITY_ARCHITECTURE.md).

## What the service and others can see

The service cannot read messages, files, names of groups, profile pictures or calls. It can see which account sends to which, when, how much, and from which internet address. It can see the moves in games, because it rolls the dice and shuffles the cards. Cloudflare, which runs it, sees the same metadata. Google learns when a phone is woken, and ExpressTURN, the relay for calls, sees the internet address and the time of a call. If "Maps" is on, OpenStreetMap sees the map area and the phone's internet address. Details: [threat model](docs/THREAT_MODEL.md).

The encryption is Signal's own library. The app as a whole has **not** had an outside security audit.

## Start

**Use it:** install the app, choose a name and a handle, you are in. Friends are added with an invitation link or a QR code. See the [deployment guide](docs/DEPLOYMENT_GUIDE.md).

**Run the service (Maintainer):** make a free Cloudflare account, put one token into GitHub, run one workflow. Steps in the same guide.

**Work on it:** see [CONTRIBUTING](CONTRIBUTING.md). One command checks the tools, runs all tests and builds the app. It needs Node 22 or newer, JDK 21 and the Android SDK.


| | |
|---|---|
| Windows | `powershell -ExecutionPolicy Bypass -File scripts\setup.ps1` |
| Linux, macOS | `sh scripts/setup.sh` |

The product name, application id, link scheme, version and the service address are set in [brand.properties](brand.properties) and nowhere else.

## Parts

| Folder | What |
|---|---|
| `android/core` | engine: encryption, database, delivery, files, groups, backup, vault, scheduled messages |
| `android/app` | screens, calls, games, assistant, maps, background work |
| `cloud` | the service (TypeScript, Cloudflare Workers and Durable Objects): passes on encrypted messages, helps calls connect, referees games |
| `site` | [website](https://vikramma27.github.io/wagtongue-app/); `python scripts/site.py --repo vikramma27/wagtongue-app` builds it, the repository `wagtongue-app` publishes it |
| `scripts` | setup, icons, sounds, design tokens, licence list |
| `.github/workflows` | `build.yml` tests and builds, `service.yml` tests and deploys the service, `rules.yml` checks the rules of the project, `repro.yml` builds twice and compares, `backup.yml` keeps a locked backup of the service |

## Documents

Begin with the first four.

| | |
|---|---|
| [PRODUCT_SPECIFICATION](docs/PRODUCT_SPECIFICATION.md) | what it does and does not do |
| [ARCHITECTURE](docs/ARCHITECTURE.md) | how the parts work together |
| [SECURITY_ARCHITECTURE](docs/SECURITY_ARCHITECTURE.md) | keys, encryption, storage, recovery |
| [CHECKLIST](docs/CHECKLIST.md) | what is finished, what is not, known faults, test status |
| [TECHNOLOGY_SELECTION](docs/TECHNOLOGY_SELECTION.md) | which tools, and what else was looked at |
| [DECISIONS](docs/DECISIONS.md) | what was decided and what it costs |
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
| [SECURITY](SECURITY.md) | how to report a weakness |
| [CONTRIBUTING](CONTRIBUTING.md) | how to build, test and change it |

## Licence

[AGPL-3.0](LICENSE), because the encryption library is. Whoever is given the app may ask for its source.
