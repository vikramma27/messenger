# Testing strategy

Tests use the real thing wherever that is possible: real engines, the real encryption, and the real service, run on the build computer through `cloud/dev-server.mjs` (Miniflare/workerd; Node 22 or newer and `npm ci` in `cloud/`). Only what a build machine does not have is replaced: the security chip, the microphone, the camera and the radio, and Cloudflare itself. The `:core` and `:app` tests are Robolectric tests: they run the Android client on the JVM, not on a phone.

| Level | What | Where | Runs |
|---|---|---|---|
| Service | protocol, limits (messages a day, database size, file shares), sign-up and proof of work, sign-in, storage, blobs and when they leave, messages passed straight on (lost confirmations, broken connections, restart), pairing, game rules, whole games played by computer players, measured cost of actions | `cloud/test` (<!--n:service-->162<!--/n--> tests, `npm test`), types by `npm run check` | each build (`build.yml`, `service.yml`) |
| Engine | two and three phones over the real service (`dev-server.mjs`): messages, groups, edits, receipts, order, offline queue, damaged sessions, changed keys, files, old files from another phone (two people, group, second phone, nobody has it, strangers, wrong bytes, mobile data), view once, polls, lists, places, status, timers, linking, backup and restore, vault | `android/core/src/test` | each build |
| Calls | two and three engines, simulated media: answer, decline, unanswered, busy, both at once, groups, lost and restored connection, giving up | `CallTest` | each build |
| Assistant | language detection, quoting without inventing, replies, download that breaks off and goes on, damaged download | `AssistantTest` | each build |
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

On the real service: billing of rows and requests, hibernation timing, the TURN interface, CPU time with 100 MB uploads, the proof of work on a phone, the limits under real traffic, and everything that needs a phone (listed in [CHECKLIST](CHECKLIST.md)). The real service itself is checked with `cloud/test/probe.ts`: two pretend phones sign up, write, send files, play, and delete their accounts.
