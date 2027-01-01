# Checklist

Updated with every step of the work. Three columns, because they are different things:

- **Built**: the code is there and compiles.
- **Tested**: an automatic test for it exists in the code. Whether the tests pass is not claimed here; it is in [Test status](#test-status), filled in from the last run.
- **Seen**: used in the installed app on an emulator or a phone.

`step` in the column Tested: a step that is played on an emulator (`scripts/device`), because Android itself is what is tested.

`yes`, `part` (explained in the note), `no`. Nothing counts as finished before all three say `yes`.

## Messaging

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| One to one, groups, real-time delivery | yes | yes | yes | |
| End-to-end encryption | yes | yes | yes | |
| Text, emoji, reactions, replies | yes | yes | yes | |
| Edit, delete, forward, search | yes | yes | yes | search goes to the message, marks the words in it and stays there; arrows walk from place to place |
| Go to a day, a month or a year of a chat | yes | yes | yes | from the menu of the chat and from the search; only days with messages can be chosen |
| Read and delivery marks, typing, online and last seen | yes | yes | yes | each can be switched off |
| Pins, mute, archive, folders | yes | yes | part | `ProofsAppTest`: a muted chat stays quiet, archiving puts a chat away; `MoveTest`, `LinkedEdgesTest`: the same on a second phone |
| Scheduled messages (sent by the phone) | yes | yes | yes | arrives on time even when the process was ended by force; more than 12 hours late a message waits for the person to decide |
| Formatted text, stickers, drawings, audio files, contact cards, events with answers | yes | part | yes | event with answers from both sides |
| Drawn profile marks, chat colours | yes | part | yes | drawn with a finger at sign-up; also in notifications |
| Notes to oneself: kinds, tags, tying off | yes | yes | yes | `NotesPageTest`; phone step `new:notes` |
| Media, documents, voice messages | yes | part | yes | photo and video from the camera, picture from the gallery with words, recorded voice message, document |
| Link previews | yes | yes | yes | made by the sender's phone |
| Location pin, live location, place search | yes | part | yes | pin, live location that moves on the other phone, place search (Android's test position). Pictures and search come from OpenStreetMap (setting "Maps"); the service is never used |
| Pages for long chats, offline queue | yes | yes | part | a message written in flight mode goes out afterwards; very long chats only in tests |
| Notifications | yes | yes | yes | messages, calls, reminders, answering from the notification (`SafetyAppTest`, `NotifyLevelsTest`), permanent connection |
| Sounds: eight own voices, the phone's sounds, silence, for messages, groups and calls | yes | part | no | `SoundsTest`: choice by touch and what Android is told to play; nobody has listened on a phone |
| Files leave the service when everybody has them; old files come from another phone of the chat | yes | yes | yes | `OldFilesTest`, page tour; emulator: photo gone from the service once received, back 5.3 seconds after the other phone came online |
| Messages straight to connected phones, not stored | yes | yes | yes | `live.test.ts`, `meter.test.ts`; emulator: four messages with receipts and typing hints, 0 rows written |
| Encrypted backup and restore | yes | yes | yes | file written, app wiped, wrong key refused, everything back, messages in both directions afterwards |

## Calls

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Voice, video, groups | yes | part | part | a voice and a video call between two installs on one emulator: connected, encrypted, own camera picture; two real phones, the other side's picture and group calls not. Two phones behind strict mobile networks need a relay; tried between virtual phones, not between two real mobile networks |
| Incoming and outgoing screens, history, duration | yes | part | yes | |
| Microphone, camera, speaker, Bluetooth | yes | no | part | microphone, camera, speaker; Bluetooth needs a phone |
| Call quality, reconnection | yes | part | part | quality line seen; reconnection only in tests |
| The voice as a thread, writing for whoever cannot speak | yes | yes | part | `CallWordsTest.oneSpeaksAndTheOtherWrites`, `StrandAppTest`; written into a call in the phone step `new:writecall`; the thread that follows a real voice needs a phone |
| Picture in picture, background, notifications | yes | part | yes | small window, call in the background, both notifications; `CallLooksTest` for what the small window shows |
| Android system call integration | yes | step | yes | phone step `proofs:telecom`; the call appears in Android's own call system and can be answered there |

## Privacy and security

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Forward secrecy, recovery after a break-in | yes | yes | no | from the Signal library; `SafetyTest.aStolenCopyOpensNothingFromBeforeAndSoonNothingMore`: a copied state opens nothing from before, and nothing more once both have written again |
| Keys in Android's key store | yes | step | yes | phone step `proofs:keystore` with Android's real key store; the automatic tests use a stand-in |
| Encrypted database | yes | step | yes | phone step `proofs:database`: no message text found in the app's files on the emulator |
| App lock with the phone's lock or an own code, screenshot protection, private notifications | yes | part | part | own code by touch in `LockTest`; seen: lock with the phone's PIN, private notifications, vault black in screenshots; own code by touch in the phone step `new:lock`; not seen: fingerprint for the app |
| Sessions, devices, safety numbers | yes | yes | part | device list and safety code page; linking a second phone only in tests |
| Recovery | yes | yes | yes | |

## Vault

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Photos, videos, documents, notes, folders | yes | yes | part | `VaultTest`, `ProofsVaultTest`: pictures, videos and documents go in and out, folders keep things apart, notes behind the PIN |
| PIN, waiting times, second PIN, hiding | yes | part | part | |
| Fingerprint | yes | step | part | phone step `proofs:fingerprint` with the emulator's finger; a real finger needs a phone |
| Import, export, deletion, automatic lock | yes | part | no | |

## Assistant

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Works without network, no paid service | yes | part | part | the simple helpers, without a model |
| English, Tamil, Tanglish | yes | part | part | days and times found in an English and a Tamil message; the real models are measured on a computer (`docs/TECHNOLOGY_SELECTION.md`): English good, Tamil usable, Tanglish weak |
| Summaries, rewriting, translation, replies, questions | yes | part | no | needs a model on a phone |
| Voice to text | yes | yes | no | Android's on-device recogniser (Android 13 or newer) or a downloaded model that hears; the tests use a stand-in (`AssistantTest`, `MoreProofsTest`), how well it hears needs a phone |
| Models can be replaced | yes | yes | no | download, checksum, removal |

## Games

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Hushword, Beadfall, Homeward, Shades, Rosewood, Hemline, Twofold: rules | yes | yes | yes | in the service |
| Hushword, one to six people: four words one after the other, shared rows, points, letters seen while they are typed | yes | yes | yes | `words4.test.ts`, `words4_live.test.ts`, `FourWordsTest`, `FourWordsTableTest`; cases in `audits/EDGES-FOURWORDS.md`; on virtual phones `fourwords:` alone, bot, pair, three, line, one, timer, call, and tablet on a large screen. Sounds and touch only on a real phone |
| Rooms, invitations, turns, reconnection, saved games | yes | part | yes | against the app and between two people; the host may set a turn timer (10, 15, 30 or 60 seconds): when the time is up, the app plays that turn (in Hushword it never writes a word for anybody: the turn passes); it runs against the computer too and is a ring that counts down. Without a timer the app plays for nobody by itself |
| Chat and calls during a game | yes | yes | part | `GamesTest.theChatOpensInsideAGame`, `CallTest.theCallGoesToTheTableAndBack`; the call screen offers "Play a game together" |

## More

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Contact labels, notification choices, status, galleries | yes | part | part | status written and seen by the other side; `ChatPagesEdgesTest.whatWasSharedIsFoundByItsKind`: photos, documents, voice and links of a chat |
| Polls, shared lists, places, temporary chats, reminders | yes | part | part | poll and shared list from both sides; reminders and disappearing messages in tests; `GroupEdgesTest`: a temporary group ends on every phone |
| Journal: photos, videos and words for each thing of a list, by day | yes | yes | yes | `JournalTest`; phone step `journal` between two phones |
| Your walk: steps by day, week, month, year, cards | yes | yes | part | `WalkTest`, `WalkAppTest`, `WalkLooksTest`, `WalkKeptTest`; the emulator has no real step counter, and no count was compared with steps walked on a real phone |
| On another call: contacts see it | yes | yes | yes | `SeenTest`, `OtherCallTest`; phone step between two phones |
| Waking each other up, and oneself | yes | yes | yes | `WakesTest`, `WakeAppTest`; phone steps `waking:asked,rings,unheard,restart` |
| The phone speaks in the morning, and asks whether somebody stands | yes | yes | no | `WakeAppTest`; phone step `waking:rings` |
| Spoken answers to a wake-up | yes | part | part | `WakeWordsTest`, `TonguesTest`; the engine was tried with made-up Tamil and English voices on a computer, on virtual phones the Tamil file was fetched and it listened to silence; no person has spoken to it yet |
| Several phones for one account | yes | yes | no | |
| Encrypted copy in the person's own Google Drive | yes | part | no | `CloudPageTest`, `AtticTest`, all over a stand-in for Google: never tried with a real Google account |
| Service address can be changed | no | no | no | a new address needs a new APK, and the app refuses invitations that name another address |
| Tablets and foldables | yes | part | part | two panes on wide screens; every page is drawn and looked through at tablet size (`TourTest.everyPageOnATablet`), landscape on the emulator; `proofs:fold` opens and closes the screen while something is being written; no real foldable |
| Accessibility: TalkBack, large text | yes | no | part | large text in the page tour; TalkBack not |

## Service

| | State |
|---|---|
| Service code and its tests | done; <!--n:service-->471<!--/n--> tests, see Test status |
| Open sign-up with proof of work, limits per account | in the code and in tests; proof of work not measured on a phone |
| Deployment workflow `service.yml` and `cloud/deploy.mjs` | in use since 24 December 2026; checks after each deployment that the stored part answers |
| Real Cloudflare: billing of rows, hibernation timing, TURN interface, CPU time with 100 MB uploads | not verified |
| Relays for calls (TURN) | ExpressTURN, and Metered for voice calls that find no other way; free accounts without a card, counted by the service |

## Delivery

| | State |
|---|---|
| Release build under 50 MB | `build.yml` fails above 50 MB; nothing of the app itself is shrunk away, and every build checks that all sounds are inside |
| Signing key | `android/release.keystore` and `keystore.properties`, outside the repository; needs a safe copy |
| Build workflow (`build.yml`) | runs on every push to `main`, and by hand for a branch: service, engine and app tests, lint, known weaknesses, signed installers. Whole and green for `test-3`, and on 25 December 2026 for `41667b3` (run 51813530902), a state without the voice thread, writing in calls, the notes and the copy in Google Drive. A run called "Only what was asked for" is not a whole one, also when it is green. Installers built there and here carry the same signature |
| Repository on GitHub with Actions and Pages | the source with Actions; a second, public repository holds the website and the installers |
| Website | built by `scripts/site.py`, with pictures from the emulator; published since 25 December 2026, with the installer to download |
| Product name | Wagtongue; on 24 December 2026 no same or similar app on Google Play or the App Store |
| Test versions | `test-1` to `test-3` are releases with their installer |
| Releases | every version since 1.0.0 (26 December 2026), with its installer, its SHA-256 and what is proven in it: [CHANGELOG.md](CHANGELOG.md) |

## Requirements, line by line

From the requirement text (the Maintainer keeps it, it is not in this repository). Where it asks users to host a server, the owner's later instruction (a cloud service, nobody hosts) overrides it. `ok` means the code has it; what was seen on the emulator is in the tables above. Nothing was seen on a real phone.

| Section | Line | State | Note |
|---|---|---|---|
| 4.1 | one-to-one, groups, real-time, E2E, text, emoji, reactions, replies, edit, delete, forward, search, receipts, typing, last seen, pins, mute, archive, media, documents, voice messages, link previews, pagination, offline queue, notifications, backup | ok | see Messaging |
| 4.2 | audio, video, group calls (32, video 8), call screens, history, mute and camera, audio devices, duration, quality indicator, picture in picture, background, notifications, reconnection | ok | tests use simulated media; two installs on one emulator were connected for real |
| 4.2 | Android system call integration | ok | `calls/Phone.kt`; seen on the emulator |
| 4.3 | E2E with forward secrecy and post-compromise security, keys in Android's key store, encrypted storage, biometric lock, sessions, no content in logs, private notifications, screenshot protection, secure attachments, backup and recovery | ok | key store and encrypted database seen on the emulator |
| 4.3 | outside review | missing | no outside security audit |
| 4.4 | vault: images, videos, documents, notes, biometric, encryption, folders, import and export, secure deletion, automatic lock, second PIN | ok | |
| 4.5 | on-device AI, no paid API, English, Tamil, Tanglish, summaries, rewriting, translation, smart replies, model replacement | part | measured on a computer: Tanglish is weak even with the larger Gemma; not measured on a phone |
| 4.5 | voice transcription | part | on the phone from Android 8 on, English, Tamil and both; measured with recordings of real people (docs/TECHNOLOGY_SELECTION.md): about one word in ten wrong in English, one in three in Tamil. Not heard on a real phone |
| 4.6 | Ludo, UNO-style games, a hidden word and four in a row; rooms; invitations; turns; authoritative service; persistence; reconnection; chat; game in a call | ok | seen on the emulator, against the app and between two people |
| 4.7 | privacy controls, contact labels, notification choices, status, galleries, shared lists, location with consent, temporary chats, devices, productivity (reminders, scheduled messages) | ok | |
| 5, 5.2 | no mandatory paid service | part | free plans only; the limits stop the service instead of charging; Cloudflare is an outside service that sees metadata |
| 5.3 | cost analysis | ok | [COST_AND_MAINTENANCE](COST_AND_MAINTENANCE.md) |
| 5.3 | calls, TURN, without recurring cost | part | TURN is optional and capped; without it some calls fail |
| 6.3 | AICore, other models replaceable | ok | the library for the phone's own model is not open source |
| 7 | one setup command; few accounts | part | `scripts/setup.sh`, played on an empty Linux computer by the workflow Repro; `setup.ps1` on an empty Windows computer by the same workflow |
| 7 | automated database migrations | ok | service: a migration list; phone: Room, version 8, with tests of the steps |
| 8 | original design, dark and light, tablets, accessibility | part | Loom; no real tablet, no foldable, and nobody has listened to it with TalkBack |
| 9 | tests of each kind; static analysis; vulnerability check | part | tests exist; lint and the check for known weaknesses run on GitHub with every full run and passed on 24 December; security tests are partial |
| 12 | all listed documents | ok | |
| 12 | repository under the owner's account, push, Actions installers, immersive Pages site | ok | |
| 13 | builds, installs, passes tests | ok | see Test status; installed on an emulator with the size and Android version of a Galaxy S26 Ultra, not on a real phone |
| 13 | screenshots from the emulator at milestones | ok | |

## Outside parts

What does not belong to the project and can change without it. Costs, limits and ways out: [COST_AND_MAINTENANCE](COST_AND_MAINTENANCE.md#every-outside-dependency).

| Part | Needed for | Without it |
|---|---|---|
| Cloudflare Workers and Durable Objects | accounts, messages, files, games | nothing new arrives; what is on the phones stays |
| Firebase Cloud Messaging | waking a phone | the app's own line with a permanent notification, or a check every 15 minutes |
| Google Drive, Blomp or another cloud (WebDAV), by choice | a person's own copy of everything | the encrypted file in a folder, and the recovery key |
| Cloudflare STUN; ExpressTURN and Metered as relays | calls | no calls between networks; with STUN alone some strict mobile networks cannot meet |
| GitHub | source, builds, website, installers | the scripts build on a computer; the website is plain files |
| OpenStreetMap | map and place search | places go as numbers |
| Hugging Face | downloading a language model | the phone's own model or the simple helpers |
| Android's recogniser, Google's model on the phone | voice to text, the assistant | the button is not offered |

## To be set up by hand

Done once by the Maintainer, each described in [DEPLOYMENT_GUIDE](DEPLOYMENT_GUIDE.md).

| What | Where | Without it |
|---|---|---|
| Cloudflare account and token (`CLOUDFLARE_API_TOKEN`) | GitHub secret | the service is not deployed |
| Signing key (`SIGN_KEYSTORE`, `SIGN_PASSWORD`, `SIGN_ALIAS`) | GitHub secrets, a copy kept safe | no installer that updates the app |
| Firebase project (`FCM_KEY`, `GOOGLE_SERVICES`) | GitHub secrets | the app keeps its own line |
| Relays for calls (`EXPRESSTURN_USERNAME`, `EXPRESSTURN_PASSWORD`, `METERED_SECRET_KEY`), optional; Cloudflare's own (`TURN_KEY_ID`, `TURN_KEY_TOKEN`) is not used | GitHub secrets | some calls between strict mobile networks fail |
| Backups (`ADMIN_TOKEN`, `BACKUP_KEY`) | GitHub secrets, set; daily into a private repository (`BACKUP_REPO`, `BACKUP_DEPLOY_KEY`), made and restored on 26 December 2026 | no copy of the accounts: a lost service loses them |
| Words that must not appear (`PERSONAL_WORDS`), optional | GitHub secret | the check for personal names knows only its own list |

## Known faults

- If the service loses an account, the person has to open a new one in the app. The chats on the phone stay; contacts with an older version of the app have to connect again (see [INFRASTRUCTURE](INFRASTRUCTURE.md#backups)).
- The service address cannot be changed in the app.
- The live service is backed up once a day. If Cloudflare loses its storage, what was registered after the last backup is gone; the chats on the phones stay.
- The copy in Google Drive has never met a real Google account.
- Opening a game inside a video call can stand still for up to about ten seconds on the virtual phones, which have no graphics chip; Android then sometimes says that the app does not respond. Measured alike in 1.7.2, 1.8.1 and 1.9.0 (`scripts/device/two.py`, `stalls`). Not measured on a real phone.
- Android 8.0 itself can end an app whose window closes in the moment a screen reader is switched on; Google mended that in 8.1.
- Nothing was seen on a real phone. The real service was checked with two pretend phones (`cloud/test/probe.ts`), not under load.

## Limits that stay

- Nobody outside has audited the app.
- The service, and Cloudflare, see who writes to whom and when, and the moves in games. With "Maps" on, OpenStreetMap sees the map area and the phone's internet address. ExpressTURN, the relay for calls, sees at every call the phone's internet address and the time, not what is said.
- Free-plan limits can stop the service until 00:00 UTC.
- One person with many internet addresses can fill the 2,000 places or spam.
- AGPL-3.0: whoever gets the APK may ask for the source.
- Somebody who holds the unlocked phone sees what its owner sees.
- Deleting for all and view once depend on the other phone playing along.
- Overwriting deleted data does not reach every copy a flash memory may keep; the encryption key does.
- Without Google (by choice, or on a phone without Google services) a permanent notification stays, or messages come after up to 15 minutes. An app the person has force-stopped, and Samsung's "deep sleeping apps", get no wake-up signal. Wake-ups that show nothing may make Android lower their priority.
- Google's library for the phone's own language model (ML Kit) is not open source; `-PphoneAi=false` builds without it.

## Test status

Written tests, counted from the source by `scripts/counts.py`; the rule check `test-counts` fails when a number here differs from the source. Whether they pass is shown by the last run of `build.yml`, not claimed here.

| Suite | Tests | Where |
|---|---|---|
| Service | <!--n:service-->471<!--/n--> | `cloud/test`, `npm test` |
| Engine | <!--n:engine-->757<!--/n--> | `android/core/src/test` |
| Screens and flows of the app | <!--n:app-->3233<!--/n--> | `android/app/src/test` |
| All | <!--n:all-->4461<!--/n--> | |

The engine and app tests run the real Android client (Robolectric) against the real service through `cloud/dev-server.mjs` (Node 22 or newer, `npm ci` in `cloud/`).

### Emulator run

24 December 2026, Android emulator with the screen of a Galaxy S26 Ultra, two installs side by side (the release build and the debug build), against the service on the build computer.

| What | Result |
|---|---|
| Sign-up of two people, invitation pasted, conversation both ways | ok, 6 and 9 seconds including the proof of work, on a slow emulator |
| Process ended by force, phone restarted | messages and scheduled messages still arrive without opening the app |
| Call to a dark, locked phone | rings full screen, answered, ended, no notification left |
| Update over the older version | data kept |
| App wiped, restored from the backup file | everything back; a wrong key is refused |
| Flight mode | the message waits and goes out afterwards |
| Text of messages in the app's files | none found |
| Messages between two connected phones | 4 messages with receipts and typing hints: 24 frames, no row written, nothing left on the service |
| A photo after both have it | gone from the service |
| Restored without photos, other phone switched off | blurred preview, "Asking the other phones" by itself; the photo is back 5.3 seconds after the other phone comes online |
| Document of 95 MB through the app | received, service empty again, no crash |
| Crash log | empty |

Found and fixed in these runs, each with a test where one is possible: calls answered from Android's own button, a lost camera, a moved clock, search that opened the wrong place, long press inside a message, permissions after a restore, messages that never disappeared or kept the wrong time when a receipt overtook the service's answer, the place page that was blocked while looking for the position, games against the app that went on without the person, and a black clock on the coloured top of a call. The last two were fixed after the emulator run: tests cover them, the emulator has not shown them again.

### Version 1.9.0 on virtual phones

31 December 2026, GitHub's machines, against the live service. Version 1.9.1 of the same day differs only in what the notifications of a hidden chat say; that is covered by tests of the app, not by a visit of its own. Where two phones are named, two virtual phones ran beside each other.

| What | Android | Result |
|---|---|---|
| The app updates itself, by hand and by itself | 8.0, 10, 14, 15 | ok; by itself seen on 14 and 15, on 8.0 and 10 Android wants one touch |
| 1.8.1 replaced by 1.9.0 | 14 | chats and all permissions kept, the app runs again without being opened |
| 1.9.0 replaced by 1.9.1 | 16 | the published 1.9.0 finds the published 1.9.1 and installs it; with both built for the machine, messages arrive before and after. The public file itself is for ARM: translated on these machines it cannot even sign up, so it was not tried whole |
| Listening room, two phones | 8.0, 10, 14, 15 | play, pause, back to the beginning and the app in the background: both together, to about a second as far as two screens can be compared |
| Captions, two phones | 15 | 22 of 37 different spoken words, then "this phone does not keep up": the machine is too slow |
| Silent SOS, support, patches, status, guess, word chain | 8.0, 10, 14, 15, not each on each | ok |
| Camera and microphone before, in and after calls, two phones | 15 | never on when they should not be, asked of Android 26 times |
| Game in a video call, two phones | 14, 15, 16 | works, with the stalls named under Known faults |
| Homeward and Shades for two | 14 | ok; Shades to its end |
| Keyboard on every page with a field | 15 | the field stays in sight |
