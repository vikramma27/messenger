# Checklist

Updated with every step of the work. Three columns, because they are different things:

- **Built**: the code is there and compiles.
- **Tested**: an automatic test for it exists in the code. Whether the tests pass is not claimed here; it is in [Test status](#test-status), filled in from the last run.
- **Seen**: used in the installed app on an emulator or a phone.

`yes`, `part` (explained in the note), `no`. Nothing counts as finished before all three say `yes`.

## Messaging

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| One to one, groups, real-time delivery | yes | yes | no | |
| End-to-end encryption | yes | yes | no | |
| Text, emoji, reactions, replies | yes | yes | no | |
| Edit, delete, forward, search | yes | yes | no | |
| Read and delivery marks, typing, online and last seen | yes | yes | no | each can be switched off |
| Pins, mute, archive, folders | yes | part | no | engine tested, screens only in the page tour |
| Scheduled messages (sent by the phone) | yes | yes | no | tests in `TalkTest`; the alarm in `Timers.kt` needs a phone; more than 12 hours late a message waits for the person to decide |
| Formatted text, stickers, drawings, audio files, contact cards, events with answers | yes | part | no | twelve-kind attachment sheet is in the page tour; sending is tested for part of them |
| Drawn profile marks, chat colours | yes | part | no | |
| Media, documents, voice messages | yes | part | no | sending is tested, recording needs a phone |
| Link previews | yes | part | no | made by the sender's phone |
| Location pin, live location, place search | yes | part | no | pictures and search come from OpenStreetMap (setting "Maps"); the service is never used; needs a phone and the internet |
| Pages for long chats, offline queue | yes | yes | no | |
| Notifications | yes | no | no | needs a phone |
| Encrypted backup and restore | yes | yes | no | |

## Calls

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Voice, video, groups | yes | part | no | who rings whom is tested with simulated media; sound and picture need phones. Two phones behind strict mobile networks may not connect without TURN (optional, needs the Maintainer's secrets) |
| Incoming and outgoing screens, history, duration | yes | part | no | |
| Microphone, camera, speaker, Bluetooth | yes | no | no | needs a phone |
| Call quality, reconnection | yes | part | no | reconnection logic has tests |
| Picture in picture, background, notifications | yes | no | no | needs a phone |
| Android system call integration | yes | no | no | registered with Android as a call through `androidx.core.telecom` (`calls/Phone.kt`), full-screen incoming call, phone-call foreground service; needs a phone |

## Privacy and security

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Forward secrecy, recovery after a break-in | yes | yes | no | from the Signal library |
| Keys in Android's key store | yes | no | no | tests use a stand-in, needs a phone |
| Encrypted database | yes | no | no | tests use a plain one, needs a phone |
| App lock, screenshot protection, private notifications | yes | no | no | needs a phone |
| Sessions, devices, safety numbers | yes | yes | no | |
| Recovery | yes | yes | no | |

## Vault

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Photos, videos, documents, notes, folders | yes | part | no | |
| PIN, waiting times, second PIN, hiding | yes | part | no | |
| Fingerprint | yes | no | no | needs a phone |
| Import, export, deletion, automatic lock | yes | part | no | |

## Assistant

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Works without network, no paid service | yes | part | no | |
| English, Tamil, Tanglish | yes | part | no | detection and simple replies are tested; quality of a real model is not |
| Summaries, rewriting, translation, replies, questions | yes | part | no | needs a model on a phone |
| Voice to text | yes | no | no | needs a phone; only where Android 13 or newer offers an on-device recogniser |
| Models can be replaced | yes | yes | no | download, checksum, removal |

## Games

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Homeward, Shades, Bazaar: rules | yes | yes | no | in the service |
| Rooms, invitations, turns, reconnection, saved games | yes | part | no | service tested, screens in `GamesTest` |
| Chat and calls during a game | yes | no | no | the game page opens the chat; the call screen offers "Play a game together" |

## More

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Contact labels, notification choices, status, galleries | yes | part | no | |
| Polls, shared lists, places, temporary chats, reminders | yes | part | no | |
| Several phones for one account | yes | yes | no | |
| Service address can be changed | part | part | no | `moveServer` and its test exist in the engine; no screen, and the app refuses links that name another address. A new address needs a new APK |
| Tablets and foldables | yes | no | no | two panes on wide screens |
| Accessibility: TalkBack, large text | yes | no | no | |

## Service

| | State |
|---|---|
| Service code and its tests | done; 86 tests, see Test status |
| Open sign-up with proof of work, limits per account | in the code and in tests; proof of work not measured on a phone |
| Deployment workflow `service.yml` and `cloud/deploy.mjs` | written; rehearsed against a pretend Cloudflare, never against a real account |
| Real Cloudflare: billing of rows and WebSocket pings, hibernation timing, TURN interface, CPU time with 25 MB uploads | not verified, cannot be without an account |
| TURN | off until the Maintainer adds `TURN_KEY_ID` and `TURN_KEY_TOKEN` |

## Delivery

| | State |
|---|---|
| Release build under 30 MB | `build.yml` fails above it; no release build seen by the author of this page |
| Signing key | a keystore file and `keystore.properties` exist in `android/`; the repository secrets were not checked |
| Build workflow (`build.yml`) | written, never run on GitHub |
| Repository on GitHub with Actions and Pages | not done: nothing is pushed |
| Website | being redesigned |
| Product name | open |
| Release 1.0.0 | not released |

## Requirements, line by line

From [the requirement text](requirements/App_to_create_261223_134531.md). Where it asks users to host a server, the owner's later instruction (a cloud service, nobody hosts) overrides it. `ok` means the code has it; nothing here was seen on a phone.

| Section | Line | State | Note |
|---|---|---|---|
| 4.1 | one-to-one, groups, real-time, E2E, text, emoji, reactions, replies, edit, delete, forward, search, receipts, typing, last seen, pins, mute, archive, media, documents, voice messages, link previews, pagination, offline queue, notifications, backup | ok | see Messaging |
| 4.2 | audio, video, group calls (6, video 4), call screens, history, mute and camera, audio devices, duration, quality indicator, picture in picture, background, notifications, reconnection | ok | only simulated media tested |
| 4.2 | Android system call integration | ok | `calls/Phone.kt`; not seen on a phone |
| 4.3 | E2E with forward secrecy and post-compromise security, keys in Android's key store, encrypted storage, biometric lock, sessions, no content in logs, private notifications, screenshot protection, secure attachments, backup and recovery | ok | key store and encrypted database untested on a phone |
| 4.3 | outside review | missing | no outside security audit |
| 4.4 | vault: images, videos, documents, notes, biometric, encryption, folders, import and export, secure deletion, automatic lock, second PIN | ok | |
| 4.5 | on-device AI, no paid API, English, Tamil, Tanglish, summaries, rewriting, translation, smart replies, model replacement | ok | quality of real models not tested |
| 4.5 | voice transcription | part | on-device recogniser, Android 13 or newer |
| 4.6 | Ludo, UNO-style, Business-style games; rooms; invitations; turns; authoritative service; persistence; reconnection; chat; game in a call | ok | screens not seen on a phone |
| 4.7 | privacy controls, contact labels, notification choices, status, galleries, shared lists, location with consent, temporary chats, devices, productivity (reminders, scheduled messages) | ok | |
| 5, 5.2 | no mandatory paid service | part | free plans only; the limits stop the service instead of charging; Cloudflare is an outside service that sees metadata |
| 5.3 | cost analysis | ok | [COST_AND_MAINTENANCE](COST_AND_MAINTENANCE.md) |
| 5.3 | calls, TURN, without recurring cost | part | TURN is optional and capped; without it some calls fail |
| 6.3 | AICore, other models replaceable | ok | the library for the phone's own model is not open source |
| 7 | one setup command; few accounts | part | `scripts/setup` exists, not run by the author of this page; deployment needs a Cloudflare account, a token and a GitHub secret |
| 7 | automated database migrations | part | service: a migration list; phone: Room, version 1, no migration needed yet |
| 8 | original design, dark and light, tablets, accessibility | ok | Loom; TalkBack and tablets untested on devices |
| 9 | tests of each kind; static analysis; vulnerability check | part | tests exist; lint and osv-scanner are in `build.yml`, never run on GitHub; security tests are partial |
| 12 | all listed documents | ok | |
| 12 | repository under the owner's account, push, Actions installers, immersive Pages site | missing | nothing is pushed; site in work |
| 13 | builds, installs, passes tests | not shown | see Test status; no install on a phone |
| 13 | screenshots from the emulator at milestones | part | pictures of pages come from the Robolectric page tour, not from an emulator |

## Known faults

- If the service loses an account, the app cannot register again and a backup cannot restore it (see [INFRASTRUCTURE](INFRASTRUCTURE.md#backups)).
- The service address cannot be changed in the app.
- Nothing was seen on a real phone or against a real Cloudflare account.

## Limits that stay

- Nobody outside has audited the app.
- The service, and Cloudflare, see who writes to whom and when, and the moves in games. With "Maps" on, OpenStreetMap sees the map area and the phone's internet address.
- Free-plan limits can stop the service until 00:00 UTC.
- One person with many internet addresses can fill the 500 places or spam.
- AGPL-3.0: whoever gets the APK may ask for the source.
- Somebody who holds the unlocked phone sees what its owner sees.
- Deleting for all and view once depend on the other phone playing along.
- Overwriting deleted data does not reach every copy a flash memory may keep; the encryption key does.
- With no push service, a phone that is not connected gets messages after up to 15 minutes.
- Google's library for the phone's own language model (ML Kit) is not open source; `-PphoneAi=false` builds without it.

## Test status

Tests defined in the code (counted by the author of this page from the source; no result was seen):

| Suite | Tests | Where |
|---|---|---|
| Service | 86 | `cloud/test`, `npm test` |
| Engine | 31 | `android/core/src/test` (`TalkTest` 17, `PartsTest` 9, `MoveTest` 5) |
| Assistant | 5 | `AssistantTest` |
| Calls | 13 | `CallTest` |
| Games screens | 4 | `GamesTest` |
| Page tour | 5 | `TourTest` |
| Vault screens | 1 | `VaultTest` |
| Times | 1 | `TimesTest` |

The engine and app tests run the real Android client (Robolectric) against the real service through `cloud/dev-server.mjs` (Node 22 or newer, `npm ci` in `cloud/`).

<!-- RESULTS -->
