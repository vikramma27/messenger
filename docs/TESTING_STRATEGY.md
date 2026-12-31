# Testing strategy

Tests use the real thing wherever that is possible: real engines, the real encryption, and the real service, run on the build computer through `cloud/dev-server.mjs` (Miniflare/workerd; Node 22 or newer and `npm ci` in `cloud/`). Only what a build machine does not have is replaced: the security chip, the microphone, the camera and the radio, and Cloudflare itself. The `:core` and `:app` tests are Robolectric tests: they run the Android client on the JVM, not on a phone.

| Level | What | Where | Runs |
|---|---|---|---|
| Service | protocol, limits (messages a day, database size, file shares), sign-up and proof of work, sign-in, storage, blobs and when they leave, messages passed straight on (lost confirmations, broken connections, restart), pairing, game rules, whole games played by computer players, measured cost of actions | `cloud/test` (<!--n:service-->468<!--/n--> tests, `npm test`), types by `npm run check` | each build (`build.yml`, `service.yml`) |
| Engine | two and three phones over the real service (`dev-server.mjs`): messages, groups, edits, receipts, order, offline queue, damaged sessions, changed keys, files, old files from another phone (two people, group, second phone, nobody has it, strangers, wrong bytes, mobile data), view once, polls, lists, places, status, timers, linking, backup and restore, vault | `android/core/src/test` | each build |
| Calls | two and three engines, simulated media: answer, decline, unanswered, busy, both at once, groups, lost and restored connection, giving up | `CallTest` | each build |
| Assistant | language detection, quoting without inventing, download that breaks off and goes on, damaged download | `AssistantTest` | each build |
| Suggested words | spellings, kinds, privacy between chats, habits, places, the offer; sixty invented days with numbers in `build/measurements` | `HabitsTest`, `RoundsTest`, `RepliesTest`, `OffersLooksTest` | each build |
| Screens | first start, conversation, vault, then **every page** with real data in light and dark, small and large text, phone and tablet; pictures are kept as evidence | `TourTest`, `VaultTest` | each build |
| Phone | installation, permissions, notifications, foreground service, real encryption chip, SQLCipher, camera, rotation, process death, reboot | emulator of an S26 Ultra | before a release |
| Analysis | `tsc` (`npm run check`), `wrangler deploy --dry-run`, Android Lint | | each build |
| Weaknesses | `osv-scanner` over the app's and the service's lock files | | each build |

## What the requirements ask for and where it is tested

| Asked for | Test |
|---|---|
| Network failure, offline | engine: server stopped and started during sending; phone switched off and on |
| Message reliability | engine: nothing lost, nothing twice, right order |
| Security, authentication | service: signatures, used-up numbers, foreign tokens, limits; engine: strangers with a link code, changed keys, damaged data; vault: waiting times, second PIN |
| Sign-up, spam | service: proof of work right and wrong, used-up and foreign nonces, address limit, account ceiling |
| Database | round trip through backup and restore of every table; the schema files are kept as evidence of each build; a change of the version needs a migration, and `Db` refuses to open without one |
| Call recovery | `lostConnectionComesBack`, `lostConnectionEndsAfterAWhile` |
| Games in step | service: every seat sees the same revision; reconnect in the middle; phone tests with two players |

## Rules

- A bug gets a test that fails first.
- No fixed waiting times: tests wait for a state, with a limit.
- No test needs the internet.
- Each class of app tests gets a Java process of its own: a picture test that stops the screen clock would stop it for the next class too.
- The database steps of the service that are in use are locked by their fingerprints: new steps go to the end.

## Not tested

On the real service: billing of rows and requests, hibernation timing, Cloudflare's own TURN interface (not set up), CPU time with 100 MB uploads, the proof of work on a phone, the limits under real traffic, and everything that needs a phone (listed in [CHECKLIST](CHECKLIST.md)). The real service itself is checked with `cloud/test/probe.ts`: two pretend phones sign up, write, send files, play, and delete their accounts.

## Two phones at once

Some things cannot be shown on one phone, because Android gives the sound and the call to one app at a time. For these `scripts/device/two.py` starts two virtual phones, each with a drawn person before its camera:

- `call,table,play,states,end`: a video call and a game inside it.
- `strict,gap`: Android is asked who holds the camera and the microphone before, during and after a call; and the network goes in the moment of the answer.
- `music`: a song in the listening room. Android's own list of players says whether both phones play, and the two pages are compared.
- `read`: captions. A voice of the machine speaks sentences into the call, and the words on the other phone are counted.

`scripts/device/updates.py` publishes nothing: it takes two test releases, updates the app by hand and by itself, and looks whether the new version runs again without being opened. `scripts/device/older.py` puts the newest app over an older one and compares the chats and every permission.

What these do not show: how well captions follow real voices, how loudspeakers and Bluetooth headphones of two real phones play together, and what the makers of phones do to apps in the background.

## Measured on 25 December 2026

Release build on GitHub's virtual phone (Android 16, x86_64, no graphics chip, shared machine: a real phone is faster), by `scripts/device/measure.py`. Each number has a limit in that file; a run whose number gets worse than its limit fails.

| What | Measured | Limit |
|---|---|---|
| Size of the app for this phone | 35.5 MB | 50 MB |
| Cold start, median of 5 | 1.8 s | 4 s |
| Warm start, median of 5 | 0.6 s | 1.5 s |
| Processor with the chat list open and nothing happening | 0.0 % of one core | 3 % |
| Processor in the background | 0.0 % of one core | 1 % |
| Voice call connected after "Answer" | 2.5 s | 8 s |
| Processor in a voice call | 8.3 % of one core | 60 % |
| Data in a minute of a voice call, both directions | 774 kB | 1,500 kB |
| Frames missed more in a chat of 5,000 messages than in one of 60 | none | 10 points |
| Frames missed more in a chat than in Android's own settings list | 4.5 points | 10 points |
| Memory grown by opening and closing twelve pages | 2.4 MB | 40 MB |

Nothing here was measured on a real phone.
