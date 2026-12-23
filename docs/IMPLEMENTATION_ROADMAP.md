# Implementation roadmap

| Phase | Content | State |
|---|---|---|
| 1 | Requirements, research, technology and design decisions | done |
| 2 | Service: accounts, keys, mailbox, files, WebSocket, STUN and optional TURN, games. First built as an own Go server, replaced by the cloud service (DECISIONS 21) | done in code; not run on a real Cloudflare account |
| 3 | Engine: encryption, database, outbox and inbox, files, groups, linking, backup, vault | done |
| 4 | Screens for everything the engine can do | done |
| 5 | Calls | done |
| 6 | Games in the app | done |
| 6a | Cloud service, open sign-up with proof of work, free-plan limits, deployment workflow | done in code; deployment rehearsed against a pretend Cloudflare only |
| 6b | Scheduled messages, maps, contact cards, events, stickers, drawings, audio files, new design (Loom) | done in code; see CHECKLIST for what was tested |
| 7 | Assistant | done |
| 8 | Tests, analysis, emulator, real screenshots | see [CHECKLIST.md](CHECKLIST.md) |
| 9 | Build workflows, website, release (1.0.0, not released yet) | see [CHECKLIST.md](CHECKLIST.md) |

## Later, if somebody misses it

In order of use for the effort: import of chats from other messengers; UnifiedPush as an additional way to wake the app; calls with more people through an optional media server with a second layer of encryption; a screen to change the service address, and a way to register again when the service lost an account; the proof of work measured on real phones; a desktop program; an outside security audit before the app is offered to people beyond the own circle.
