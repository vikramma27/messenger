# Testing strategy

Tests use the real thing wherever that is possible: real engines, the real encryption, the real server program on a free port. Only what a build machine does not have is replaced: the security chip, the microphone, the camera and the radio.

| Level | What | Where | Runs |
|---|---|---|---|
| Server | protocol, limits, sign-in, storage, migrations, blobs, pairing, game rules, whole games played by computer players | `server/**/*_test.go` | each build, with the race detector |
| Engine | two and three phones over a real server: messages, groups, edits, receipts, order, offline queue, damaged sessions, changed keys, files, view once, polls, lists, places, status, timers, linking, backup and restore, vault | `android/core/src/test` | each build |
| Calls | two and three engines, simulated media: answer, decline, unanswered, busy, both at once, groups, lost and restored connection, giving up | `CallTest` | each build |
| Assistant | language detection, quoting without inventing, replies, download that breaks off and goes on, damaged download | `AssistantTest` | each build |
| Screens | first start, conversation, vault, then **every page** with real data in light and dark, small and large text, phone and tablet; pictures are kept as evidence | `TourTest`, `VaultTest` | each build |
| Phone | installation, permissions, notifications, foreground service, real encryption chip, SQLCipher, camera, rotation, process death, reboot | emulator of an S26 Ultra | before a release |
| Analysis | `go vet`, `staticcheck`, `gofmt`, Android Lint | | each build |
| Weaknesses | `govulncheck`, `osv-scanner` | | each build |

## What the requirements ask for and where it is tested

| Asked for | Test |
|---|---|
| Network failure, offline | engine: server stopped and started during sending; phone switched off and on |
| Message reliability | engine: nothing lost, nothing twice, right order |
| Security, authentication | server: signatures, used-up numbers, foreign tokens, limits; engine: strangers with a link code, changed keys, damaged data; vault: waiting times, second PIN |
| Database | round trip through backup and restore of every table; schema files are compared at each build |
| Call recovery | `lostConnectionComesBack`, `lostConnectionEndsAfterAWhile` |
| Games in step | server: every seat sees the same revision; reconnect in the middle; phone tests with two players |

## Rules

- A bug gets a test that fails first.
- No fixed waiting times: tests wait for a state, with a limit.
- No test needs the internet.
