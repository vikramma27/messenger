# Wagtongue against the owner's requirements

Read: `docs/requirements/App_to_create_261223_134531.md` (all of it), committed code of branch `direct` at `c0da046b` (two later commits touch only the build file, one permission check and one line of the checklist). Nothing was run: no build, no emulator, no test. "Tested" means that an automatic test for the behaviour exists in the code, not that I saw it pass. Two areas are being changed by others at this moment: `ui/Onboarding*.kt` and the drawing of the games; findings there refer to the committed code.

Paths: `app/` = `android/app/src/main/java/app/relay/`, `core/` = `android/core/src/main/java/app/relay/core/`, `cloud/` = `cloud/src/`. Findings are numbered F1 to F34 in part 2.

Verdicts: **done, tested** / **done, untested** (built and reachable, no automatic test of the behaviour; the page tour that only opens a page and takes its picture does not count) / **half** (a part is missing, wrong or not reachable) / **missing** / **not possible** (not at no cost).

## 1. All requirements

### 2 Identity and naming

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 27 | neutral internal identifier | done, untested | `app.relay` as code package, product name only in `brand.properties:3-6` |
| 29-43 | no personal names in code, package, schema, seed, UI, comments, docs, samples, pictures, accounts, tests, notifications, configs | done, untested | text search over android, cloud, scripts, site, docs: none. Tests use "Local User", "Contact", "Host", "Guest" (`TourTest.kt:60,82`, `CallTest.kt:71`). Pictures in `site/shots` not checked one by one |
| 45-60 | role words, no invented identities | done, untested | as above; `docs/DEVELOPMENT_SETUP.md` rules |
| 62 | name, brand, logo, icon proposed | done, untested | `brand.properties`, `scripts/icon.py`, `docs/design/v2/DESIGN.md`. `README.md` still says the name is "still to be chosen" (F34) |
| 64 | no imitation of other brands | done, untested | own design "Loom"; own game names |

### 3 Vision

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 72-81 | the nine areas exist in one app | done, tested | four tabs and pages in `app/ui/Root.kt`; `TourTest` opens every page in light, dark, tablet, large text |
| 82 | one ecosystem, not loose modules | half | games, calls, chats and assistant are joined, but "Play" on a person and in a call only opens the tab (F30), and the assistant cannot look into chats by itself (F10) |
| 84, 86 | privacy, reliability, simplicity, speed, everyday use | half | see F1 to F9 |

### 4.1 Messaging

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 100 | one-to-one | done, tested | `core/Chats.kt:88`; `TalkTest.messagesArriveAndAreReadEditedAndDeleted` |
| 101 | groups | half | `core/Chats.kt:413-498`; `TalkTest.groups`. Only existing friends can be added, `Page.Invite(group)` ignores the group (F25) |
| 102 | real-time delivery | done, tested | `core/Engine.kt:199`, `cloud/home.ts:639-736`; `live.test.ts` |
| 103 | end-to-end encryption | done, tested | `core/Crypto.kt` (libsignal), `TalkTest`, `PartsTest` |
| 104 | text, emoji, reactions, replies | done, tested | `core/Chats.kt:217`, `app/ui/Composer.kt:364`, `app/ui/Bubble.kt:194`; `TalkTest`, `TourTest` |
| 105 | edit and delete | done, tested | `core/Chats.kt:191,200`; `TalkTest`. The 15-minute limit is only in the menu (`app/ui/Conversation.kt:421`), the specification says 24 hours (F34) |
| 106 | forward | half | `core/Chats.kt:236`; files that are not on the phone are left out without a word (F11) |
| 107 | search | half | all chats: `core/Db.kt:261`, `app/ui/Search.kt`, `TalkTest.searchFindsTamilAndEnglish`, `TourTest.opensAtAMessageAndHoldsAnywhere`. In a hidden chat it never finds anything (F5) |
| 108 | read and delivery marks | half | `core/Inbox.kt:218`, `app/ui/Info.kt:351`; `TalkTest`. A message to an account that no longer exists shows "sent" (F12) |
| 109 | typing | done, tested | `core/Chats.kt:290`; `TalkTest.typingAndPresence` |
| 110 | online, last seen, with choice | half | choice: `Settings.presence`. "Online" stays after the person has gone (F7); the test only checks arriving |
| 111 | pin messages (and chats) | done, tested | `core/Chats.kt:223`; `TalkTest`; pinned strip `Conversation.kt:320` |
| 112 | mute | done, untested | `app/ui/ChatList.kt:386`, `Conversation.kt:302`, respected in `Notifier.kt`; no test |
| 113 | archive, organisation | half | archive, folders, hidden chats `ChatList.kt:212,398,471`; no test; hidden chats show up in other places (F6) |
| 114 | media and documents | done, tested | twelve kinds in `Composer.kt:373-409`; `TalkTest.attachmentsKeepEveryByte`, `cardsAndMeetings`, `OldFilesTest`. Weak spots F13, F23, F31 |
| 115 | voice messages | half | `Composer.kt:265,326`; the sheet and playing work; only by holding the finger, no action for a screen reader (F24); no test records or plays one |
| 116 | link previews with controls | half | `app/ui/WebCard.kt`, `Settings.linkPreviews` (off when new); no picture, field `LinkCard.image` never filled (F27); no test |
| 117 | paging, sync | done, tested | `core/Db.kt:240`; `TourTest.theChatFollowsEveryChange`. Second phone: F26 |
| 118 | offline writing, queue | half | `core/Engine.kt:263-309`; `TalkTest.nothingIsLostWithoutNetworkOrServer`; a refused message can hang for ever after "Retry" (F3) |
| 119 | message notifications | done, untested | `app/work/Notifier.kt`; tests cover only the choice of sounds (`SoundsTest`) |
| 120 | encrypted backup and restore | half | `core/Archive.kt`, `app/work/Backups.kt`; `MoveTest.aBackupBringsEverythingBack`. Failure of the daily backup is not told (F8); without the account at the service the file cannot even be read (F9); the daily job has no test |
| 122 | works on a bad network | done, tested | `TalkTest`, `live.test.ts` (broken connection, restart) |

### 4.2 Calls

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 130 | voice one to one | done, tested | `app/calls/Calls.kt:149,185`; `CallTest.callIsAnsweredAndEnded` (media simulated) |
| 131 | video | done, tested | `CallTest.videoCallShowsBothPictures` (media simulated) |
| 132 | group calls | half | up to 32 people, 8 with video (6 and 4 with version 1.1.0 in the call): `ManyTest`, `OnceTest`, `PasserTest`, `CallTest`; two real phones and real connections in one try-out, never 32 real people |
| 133 | incoming and outgoing screens | done, untested | `CallScreen.kt:188,220,331`; `TourTest.marksOnACallAreWhite` checks bar colours only |
| 134 | history | done, untested | `Calls.kt:440`, `app/ui/CallsTab.kt`; rows checked in `CallTest`, page only opened |
| 135 | microphone, camera | half | `Calls.kt:219-242`; a refused camera says nothing (F16) |
| 136 | speaker, device | done, untested | `app/calls/Phone.kt:47-61,178-233` |
| 137 | duration | done, untested | `CallScreen.kt:115` |
| 138 | quality mark | done, untested | `Rtc.kt:200-215`, `CallScreen.kt:244` |
| 139 | picture in picture | done, untested | `CallActivity.kt:106-119` |
| 140 | background | done, untested | `CallService`, `Phone.kt:260-298` |
| 141 | call notifications | half | `Phone.kt:126,245`; the hint after a call missed on the lock screen can never appear (F16) |
| 142 | reconnection | done, tested | `Calls.kt:370-398`; `CallTest.lostConnectionComesBack`, `lostConnectionEndsAfterAWhile` |
| 143 | Android call system | done, untested | `Phone.kt:167-188` |
| 145 | quality, latency, reliability, battery | half | no figure measured; relay for difficult networks only with two secrets of the owner and at most 300 times a month, and the person is not told (F29) |

### 4.3 Privacy and security

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 153 | genuine end-to-end encryption | done, tested | `core/Crypto.kt`; `TalkTest`, `PartsTest` |
| 154 | forward secrecy, recovery after a break-in | done, tested | libsignal PQXDH and Double Ratchet, keys renewed every 7 days `Crypto.kt:268-270`; `TalkTest.phonesThatLostStepRecoverByThemselves` |
| 155 | identity and device keys | done, tested | `core/Secrets.kt`, `Accounts.kt:235-328`; `MoveTest.aSecondPhoneJoinsWithACode`, `aStrangerCannotUseALinkCode`, `TalkTest.aWrongKeyInAFriendCodeIsRefused` |
| 156 | encrypted storage | done, untested | SQLCipher `core/Store.kt`, files Tink `core/Files.kt`; file part tested in `PartsTest`; the encrypted database itself is not used by the tests |
| 157 | Android key store | done, untested | `KeystoreSecrets` `core/Secrets.kt:28`; tests use a stand-in |
| 158 | fingerprint for the app | done, tested | `app/ui/AppLock.kt`, own code `core/AppCode.kt`; `LockTest`, `PartsTest.theAppsOwnCode` (code; the fingerprint itself needs a phone) |
| 159 | sessions | done, tested | tokens hashed, 24 h `cloud/store.ts:10`; `api.test.ts` "sign in" |
| 160 | nothing sensitive in logs | done, untested | six log lines, only class names (`Engine.kt:183,257,459`, `Calls.kt:130`); service logs route patterns `cloud/home.ts:274-279` |
| 161 | private notifications | half | `Notifier.kt:145-160`; reactions in hidden chats and reminders do not follow the rule for hidden chats (F6) |
| 162 | screenshot protection | done, untested | `MainActivity.kt:57,85`; vault and view-once pages always |
| 163 | attachments | done, tested | `PartsTest.filesAreEncryptedSeekableAndChecked`, `OldFilesTest.aWrongFileIsNotTakenAndAskedForAgain` |
| 164 | common weaknesses | done, tested | limits, nonces, size checks: `api.test.ts`, `cloud.test.ts`, `games.test.ts` (hostile data); osv-scanner in `build.yml:99` |
| 165 | account and session management | half | `app/ui/Devices.kt`, `SettingsPage.kt:163`; `TalkTest.leavingDeletesTheAccount`. A removed phone is left in a dead state and the promise about deletion is false (F4) |
| 166 | secure backup and recovery | half | as 120: F8, F9 |
| 168 | established protocols | done, tested | libsignal, Tink, SQLCipher, WebRTC |
| 170 | no own cryptography | done, tested | none found; recovery uses standard parts (PBKDF2, AES-GCM-HKDF) |
| 172 | no false claim; key check exists | done, tested | `SafetyPage` `Info.kt:387`; `TalkTest.aChangedKeyOfAVerifiedPersonHoldsMessagesBack`. Texts match |
| 174 | security documents | done, untested | `docs/SECURITY_ARCHITECTURE.md`, `docs/THREAT_MODEL.md`; two numbers wrong (F34) |

### 4.4 Vault

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 182 | photos, videos | done, untested | `app/ui/VaultPage.kt`; no test puts a picture in |
| 183 | documents | done, untested | same |
| 184 | notes | done, tested | `VaultTest.keepsNotesBehindItsPin` |
| 185 | fingerprint | done, untested | `VaultPage.kt`, `core/Vault.kt` |
| 186 | encrypted | done, tested | `PartsTest.theVaultOpensOnlyWithItsPin`, `guessingGetsSlower` |
| 187 | folders | half | make, fill, delete; a folder cannot be renamed `VaultPage.kt:310` (F32); no test |
| 188 | import, export | done, untested | `VaultPage.kt`; no test |
| 189 | secure deletion | done, untested | key and row destroyed, `core/Vault.kt`, limits said in the documents |
| 190 | locks by itself | done, untested | `App.kt:101`, `VaultPage.kt:279`; `LockTest` covers the app lock, not the vault's |
| 191 | decoy, concealed | done, tested | `PartsTest.theDecoyShowsAnotherVault`, `VaultTest` (second PIN); hidden from the menu `Settings.vaultHidden` |
| 193 | look at steganography (may) | missing | optional; no word about it in any document |
| 195 | concealment not called encryption | done, untested | `SECURITY_ARCHITECTURE.md` "This hides. It is not stronger encryption" |

### 4.5 Assistant

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 203 | offline | done, untested | `app/ai/Brain.kt`; no test and nobody has seen a real model answer |
| 204 | no paid interface | done, untested | none used |
| 205 | English | done, tested | `AssistantTest.knowsTheThreeWaysToWrite` (recognition of the language, not quality) |
| 206 | Tamil | half | same; the small model is "weak at Tamil" in its own text `Brain.kt:42`; transcription F20 |
| 207 | Tanglish | half | same; quality never judged with a model |
| 208 | help in conversations | done, untested | `AssistantTab.kt`, `Conversation.kt:300` |
| 209 | summaries | half | last 50 messages of a chosen chat; "only the unread" exists in the engine (`Assistant.kt:113`) but no screen asks for it (F10) |
| 210 | contextual help | half | a question on the page gets no chat content unless the chat was opened from its own menu (F10) |
| 211 | rewriting | done, untested | `Assistant.kt`, `AssistantTab.kt` |
| 212 | translation | done, untested | same |
| 213 | smart replies | done, tested | `Assistant.kt:122`, `AssistantTest.repliesInTheLanguageOfTheMessage` (simple helper) |
| 214 | transcription | half | `Ears.kt:57`; language taken from the wrong setting (F20); only Android 13 or newer |
| 215 | careful use of local data | done, tested | `AssistantTest.staysSilentWhenOff`; nothing leaves the phone |
| 217 | models and engines evaluated on real devices | half | one line in `TECHNOLOGY_SELECTION.md`; no measurement |
| 219 | model replaceable | done, tested | interface `Brain` `Brain.kt:27`; `AssistantTest.downloadGoesOnAndIsChecked` |
| 221 | small, quantised, little memory, speed | half | quantised files; the model stays in memory after use (F21); speed not measured |
| 223 | cloud AI only optional | done, untested | there is none |

### 4.6 Games (with the three later games)

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 231 | Ludo (Homeward) | done, tested | `cloud/games/ludo.ts`; `ludo.test.ts`, `GamesTest.homewardAgainstTheApp` |
| 232 | card game (Shades) | done, tested | `vannam.ts`; `vannam.test.ts`, `GamesTest` |
| 233 | business game | removed on 24 December 2026 at the wish of the Maintainer | was `santhai.ts` |
| later | Connect 4 (Beadfall) by exact rules | done, tested | `beads.ts`; `beads.test.ts` |
| later | word game (Hushword) by exact rules | done, tested | `words.ts`, eight rows, win within six; together four words of four to six letters in turns, `words4.ts`; `words.test.ts`, `turns.test.ts` |
| later | hints off when new, personal | half | `Settings.gameHints=false`; the switch does nothing in Homeward and Beadfall when the host plays the plain rules (F17) |
| later | head-to-head scores | half | `cloud/rooms.ts:201`, `store.ts:782`; `api.test.ts` "head to head", `DuelLooksTest`; offline the page says "No games yet" (F18) |
| 237 | invite contacts | done, untested | `app/games/NewGame.kt`; from a person's page and from a call only the tab opens (F30) |
| 238 | private rooms | done, tested | secret per room `rooms.ts:343`; `api.test.ts` "a game room" |
| 239 | join by invitation | done, tested | `GamesTest.aFriendJoinsAndTheTableSurvivesABreak` |
| 240 | in step | done, tested | same; `cloud.test.ts` |
| 241 | state kept | half | on the service yes (`rooms.ts:172`); the phone keeps nothing, so offline the tables are gone (F18); a table untouched for 7 days disappears without a word (`home.ts:190`) |
| 242 | reconnection | done, tested | `GamesTest.aFriendJoinsAndTheTableSurvivesABreak` |
| 243 | turns | half | the service plays for a person after 60 s, after 20 s when away, while the app says "in their own time" (F2) |
| 244 | player status | done, untested | `Pieces.kt:104` |
| 245 | chat in the game | done, untested | `GamePage.kt:131,170`; only while the invitation message exists |
| 246 | invitations in chats | done, tested | `core/Chats.kt` game message; `GamesTest` |
| 247 | play during a call | half | `CallScreen.kt:324` leaves the person in the Play tab (F30) |
| 249, 251 | legal, own material | done, untested | own rules texts, drawings, sounds (`scripts/sounds.py`, `voices.py`) |
| 253 | service decides | done, tested | `rooms.ts`; `games.test.ts` hostile input |

### 4.7 More

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 257, 272 | useful extras proposed | done, tested | polls, lists, events, cards, scheduled messages, stickers: `TalkTest.pollsListsPlacesAndStatus`, `messagesWaitForTheirTime`, `cardsAndMeetings` |
| 261 | privacy controls | done, untested | `SettingsPage.kt:126-165`; switching receipts, typing, last seen off has no test |
| 262 | contact organisation | done, untested | labels, notes, favourites `Info.kt`; stay on one phone (F26) |
| 263 | notification choices | half | `SettingsPage.kt:205-245`; status announced but never notified, the switch covers reminders in words only (F28) |
| 264 | status | done, tested | `Chats.kt:512`, `Status.kt`; `TalkTest.pollsListsPlacesAndStatus` |
| 265 | galleries | half | `Page.Gallery`; the gallery of all chats also shows hidden chats (F6) |
| 266 | shared collections | done, tested | lists `Chats.kt:610-632`; `TalkTest` |
| 267 | location with consent | half | `Map.kt`, `PlaceService.kt`; `TalkTest`. Live location ends with the process while others still see "Live" (F19) |
| 268 | temporary chats | done, tested | disappearing messages `TalkTest.messagesDisappear`; temporary groups `Engine.kt:448` without test |
| 269 | devices | half | `Devices.kt`; F4, F26 |
| 270 | productivity | half | scheduled messages tested; reminders are lost when notifications are not allowed (F28) |
| later | scheduled messages | done, tested | `Chats.kt:131-183`, `Timers.kt`; `TalkTest.messagesWaitForTheirTime` |
| later | all kinds of attachment of WhatsApp | done, tested | gallery, camera, document, location, contact, audio, poll, event, sticker, drawing, list, game `Composer.kt:373-409`; `TourTest.firstStartAndFirstTalk` sees all twelve |
| later | photos and videos of any age | done, tested | `core/Finder.kt`; ten tests in `OldFilesTest`, `TourTest.anOldPhotoComesBackFromTheOtherPhone` |
| later | own sounds and the phone's own ringtone | done, tested | `app/work/Sounds.kt`; `SoundsTest` |
| later | own app code | done, tested | `core/AppCode.kt`; `LockTest`, `PartsTest` |

### 5 Cost

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 280, 284-292 | free first | done, untested | see `TECHNOLOGY_SELECTION.md`; one part is not open source (ML Kit), can be left out with `-PphoneAi=false` |
| 294, 296 | alternatives looked at | done, untested | same document, `DECISIONS.md` |
| 302-306 | development, builds, source, CI, tests free | done, untested | GitHub free quota 2,000 minutes a month for a private repository, named in `COST_AND_MAINTENANCE.md` |
| 307-310, 312 | database, backend, sign-in, messages, files free | done, tested | Cloudflare free plan; limits stop instead of charging: `cloud.test.ts` "one account cannot use up the day", `api.test.ts` 507 |
| 311 | AI free | done, untested | on the phone |
| 313 | notifications free | done, untested | own connection, no push service; when the connection is not allowed up to 15 minutes late, said in the app `SettingsPage.kt:271` |
| 314 | monitoring | done, tested | `/healthz`, `/admin/stats`, `look.mjs`; `cloud.test.ts` "admin" |
| 315, 316 | deployment, maintenance free | done, untested | `service.yml`, `deploy.mjs` |
| 318, 320 | free resources, outside services named | done, untested | `COST_AND_MAINTENANCE.md`; self-hosting replaced by the owner's later ruling |
| 322 | limits not disguised | half | in documents yes; the app says nothing about the relay being used up (F29) and gives no reason when an upload is refused (F3, F31) |
| 326-337 | cost analysis for each dependency with ten points | half | only cost and "if it goes away"; storage, bandwidth, request limits, lock-in only for Cloudflare; OpenStreetMap's policy "was not checked" (F34) |
| 339-349 | attention to nine kinds of infrastructure | done, untested | `INFRASTRUCTURE.md`, `COST_AND_MAINTENANCE.md` |
| 351 | limits explained, alternative given | done, untested | TURN, push, group size in documents |
| 353 | no hidden paid part | done, untested | none found |
| 355, 357 | target 0, distinguished from other costs | done, untested | `COST_AND_MAINTENANCE.md` first lines |
| 145, 343 | calls behind strict networks for everybody, always | not possible | a relay without limit costs money; possible for free up to 1,000 GB a month with the owner's two secrets |

### 6 Technology

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 363-392 | own selection after research | done, untested | `TECHNOLOGY_SELECTION.md` (one table row for each choice) |
| 396-410 | architecture: separation, tests, modules, background, offline first, secure, frugal, extensible | done, tested | `ARCHITECTURE.md`; two modules; engine tests with real service |
| 414-420 | backend evaluated, few services | done, tested | one Worker, two kinds of object |
| 424-434 | AI selection: open weights, licences, quantised, runtime, GPU, memory, offline | half | runtime and two models chosen; memory only as a rule "8 GB"; no licence and no measurement written down |
| 436 | model licences documented apart from the engine | missing | neither model's licence is named in `DEPENDENCY_LICENSES.md`, `Brain.kt` or the app (F34) |
| 438 | AICore with Gemini Nano first | done, untested | `src/phoneai/PhoneBrain.kt`, first choice in `Assistant.kt:57`; never run on a phone that has it |

### 7 Setup and maintenance

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 444-450 | little work by hand | done, untested | app: nothing to set up. Owner: account, token, one secret |
| 454-463 | dependencies, configuration, defaults, database, local service, checks, builds, tests, deployment, validation automated | done, untested | `scripts/setup.ps1`, `setup.sh`, `deploy.mjs`; the scripts themselves run in no workflow |
| 464 | setup and recovery scripts | half | setup yes; recovery only as text in the guide, and the loss of the service has none (F9) |
| 466 | one command | done, untested | same scripts |
| 468 | optional integrations checked | half | `deploy.mjs` checks the token; whether TURN works is checked by nothing |
| 470 | no many accounts to start | done, untested | local service `dev-server.mjs` needs none |
| 474-479 | few parts, few dependencies | done, untested | |
| 480 | automatic backups | half | phone daily (F8); service none, on purpose |
| 481 | automatic database migrations | half | service: list with fixed fingerprints `store.ts:180`, `cloud.test.ts` "database steps". Phone: version 1, no migration, no test, a missing one crashes the start (F14) |
| 482 | automatic tests | done, untested | `build.yml:14-59` |
| 483 | reproducible builds | half | lock files and Gradle checksum; no verification of dependencies, tools by moving tags, `osv-scanner@latest` |
| 484 | versions managed | done, untested | `gradle/libs.versions.toml`, lock files |
| 485 | clear diagnostic logs | half | only class names in Android's log; a person cannot see or pass on what went wrong; `look.mjs` for the service |
| 486 | simple deployment | done, untested | one workflow |
| 487 | recovery documented | half | `DEPLOYMENT_GUIDE.md` "when a limit is reached"; account loss: "cannot be restored" (F9) |
| 489 | no constant watching | done, untested | free plan stops and starts by itself |

### 8 Design

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 495-499 | original, premium | done, untested | "Loom"; taste is the design audit's matter |
| 503-511 | modern to distinctive | done, untested | same |
| 515-518 | name, icon, colours, type | done, untested | `Tokens.kt`, `Theme.kt`, `scripts/tokens.py` |
| 519-523 | shapes, navigation, hierarchy, interaction, animation | done, untested | `DESIGN.md`, `Loom.kt`, `Root.kt` |
| 524 | dark and light | done, tested | `TourTest.everyPageLight`, `everyPageDark`; also black |
| 525 | empty states | half | most pages have one; Play and Head to head show an empty state that is false when offline or loading (F18) |
| 526 | loading states | half | skeletons on most pages; video preparation has no share and no cancel (F23), games none (F18) |
| 527 | error states | half | F3, F11, F13, F14, F16, F31 |
| 528 | accessibility | half | large text tested (`everyPageWithLargeText`), descriptions present; voice recording has no action (F24); TalkBack never tried |
| 530, 532 | clarity, one system | done, tested | one set of parts `Parts.kt`; pictures of every page |
| 534 | sizes, tablets, foldables | done, tested | two panes `Root.kt:144-154`; `everyPageOnATablet`; no fold posture |
| 536 | native patterns | done, untested | back, share, picker, shortcuts, call style |
| 538 | nothing unfinished, no dead buttons | half | F17 (switch without effect), F3 (retry without effect), F16 (hint that never comes), F25 |

### 9 Quality

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 548-549 | nothing fake or mocked | done, tested | tests run against the real service code |
| 550 | no fixed credentials | done, untested | none found |
| 551 | no button without function | half | F3, F17 |
| 552 | no placeholder pages | done, tested | none found |
| 553 | no silent errors | half | F8, F11, F12, F16, F18, F19, F31 |
| 554 | no insecure storage | done, tested | as 156, 163; `allowBackup=false`, plain HTTP forbidden (`AndroidManifest.xml:57-67`) |
| 555 | no false encryption claims | done, untested | texts compared with code |
| 556 | no needless background work | done, untested | one service while connected, a check every 15 minutes, one daily job |
| 557 | battery | done, untested | never measured |
| 558 | no leaks | half | model stays loaded (F21); no leak check |
| 562 | unit tests | done, tested | `PartsTest`, `TimesTest`, `AssistantTest`, rules tests of the service |
| 563 | integration tests | done, tested | `TalkTest`, `MoveTest`, `OldFilesTest` |
| 564 | UI tests | done, tested | `TourTest`, `GamesTest`, `VaultTest`, `LockTest`, `SoundsTest`; on the JVM, none on a device (no `androidTest` folder) |
| 565 | database tests | half | service yes; phone: no migration test, real encrypted database not used |
| 566 | network failure | done, tested | `TalkTest.nothingIsLostWithoutNetworkOrServer`, `live.test.ts` |
| 567 | offline | done, tested | same, `CallTest.offlineContactHearsAboutItLater` |
| 568 | security tests | half | protocol yes; hidden chats, screenshot block, notification privacy, log contents no (F33) |
| 569 | sign-in tests | done, tested | `api.test.ts` "accounts", `cloud.test.ts` "sign-up protection" |
| 570 | message reliability | done, tested | `TalkTest`, `live.test.ts`, `api.test.ts` "messages" |
| 571 | call recovery | done, tested | `CallTest.lostConnection…` |
| 572 | games in step | done, tested | `api.test.ts` "rooms", `GamesTest` |
| 574 | static analysis, weakness check, build check | done, tested | lint, `tsc`, dry run, osv-scanner in `build.yml` |
| 578 | disconnection | done, tested | as 566 |
| 579 | service down | done, tested | as 566 |
| 580 | process ended | half | messages safe; live location (F19) and model download (F22) stop without a word |
| 581 | lifecycle | done, untested | `CallActivity`, `rememberSaveable`; no test recreates an activity |
| 582 | permission refused | half | asked and explained in most places; camera in a call (F16), reminders (F28); no test |
| 583 | full phone | half | wrong words, crash at start (F13, F14) |
| 584 | phone restarted | done, untested | boot receiver `AndroidManifest.xml:119`; no test |
| 585 | sign-in expired | half | token renewed by itself; a removed phone ends in a dead state (F4) |
| 586 | broken upload | done, tested | `api.test.ts` "resume, range"; refused upload F31 |
| 587 | broken download | done, tested | same; `OldFilesTest` |
| 589 | what is finished is kept apart | half | `CHECKLIST.md` does it, but some lines are not so (part 3) |

### 10 to 14 Way of working, documents, acceptance

| Line | Requirement | Verdict | Evidence |
|---|---|---|---|
| 603-628 | phase 1 research and nine documents | done, untested | all in `docs/` |
| 630-645 | foundation | done, tested | structure, build, design system, navigation, storage, logs, CI |
| 647-658 | core communication | done, tested | as 4.1 |
| 660-669 | calls, vault, privacy | done, tested | as 4.2 to 4.4 |
| 671-682 | assistant, model management, games | done, tested | model management `SettingsPage.kt` (AssistantPart), `AssistantTest.downloadGoesOnAndIsChecked` |
| 684-696 | speed, hardening, accessibility, compatibility, battery, release, documents | half | no measured figures for start time, memory, battery; release not made |
| 698 | each phase verifiable | done, untested | |
| 706-725 | rules of work | half | rule 15 (documents in step) broken in several places (F34) |
| 731-749 | 17 documents | done, untested | all present |
| 751 | scripts and configuration | done, untested | `scripts/`, workflows |
| 753-764 | checklist with eight kinds of entry | half | present; wrong lines in part 3 |
| 766 | name | done, untested | Wagtongue |
| 766 | repository, code pushed, Actions make installers | done, untested | `build.yml`; not looked at on GitHub by me |
| 766 | landing page on GitHub Pages | missing | built in `site/` with real pictures, not published (the owner set it for later) |
| later | arm64 under 30 MB | done, tested | `build.yml:92` stops the build above 30,000,000 bytes; 29.27 MB according to the checklist, so little room |
| later | two independent audits | missing | set for later |
| 776 | builds | done, tested | `build.yml` |
| 777 | installs on supported devices | done, untested | emulator according to the checklist; no real phone |
| 778 | complete, consistent UI | half | F3, F4, F17, F18 |
| 779 | messaging works | done, tested | with the exceptions above |
| 780 | real encryption | done, tested | |
| 781 | calls work | done, tested | with simulated media |
| 782 | local data secured | done, untested | |
| 783 | offline AI works | half | never seen with a model |
| 784 | games work | half | F2 |
| 785, 786 | interruptions, lifecycle | half | F19, F22 |
| 787 | tests pass | done, untested | not run by me |
| 788 | limits documented | done, untested | |
| 789 | reproducible procedures | done, untested | |
| 790 | nothing paid | done, untested | |
| 791 | easy to keep | done, untested | |
| 795 | headless, pictures at milestones | done, untested | a rule for the maker; not visible in the code |
| 801-824 | research first, priorities, reasons, documents, then build | done, untested | `DECISIONS.md`, `TECHNOLOGY_SELECTION.md` |

## 2. To build or repair

Ordered by worth for a person using the app. Every entry was checked in the code twice unless it says "suspected".

### F1 An invitation sent as a link cannot be tapped (small)
**Wrong:** "Send as a link" shares only the bare text `wagtongue://join?h=…` (`core/Links.kt:25`, `app/ui/People.kt:235`). WhatsApp, SMS and mail do not make such text tappable, and there is no sentence that says what it is or how to get the app. The service has an https page for exactly this (`cloud/page.ts:6`, `home.ts:364`), and the app can already read such a link when it is pasted (`Links.kt`, https with `#`), but nothing in the app makes one. The page's own text is from the time of the home server: "This private server is running. Open an invitation link to join it."
**Complete:** shared text: "I would like to talk to you on Wagtongue. Open this on your phone: https://<service>/#h=…&u=…&k=…&s=…" (all of it behind `#`, which never reaches the service). The page: name, "X invites you" is not shown by the server but read from the fragment, one large button "Open in Wagtongue", second line "No app yet? Ask the person who invited you for it, install it, then open this link again", and the code as text to copy. Texts without "server". Copy gives the same https link. The QR code may keep the short form.
**Test:** round trip of the https form in `PartsTest.invitationsSurviveTheWayThroughALink`; in `api.test.ts` the page text; in `TourTest` the share intent's text starts with `https://`.

### F2 The service plays for people after 60 seconds, after 20 when they are away (medium)
**Wrong:** `cloud/config.ts:99-100` (60,000 and 20,000 ms, not changed in `wrangler.jsonc`), `cloud/rooms.ts:236-245`, move made at `rooms.ts:123`. The Play page and the site say "Everybody plays on their own phone and in their own time" (`app/games/PlayTab.kt:107`). A game over a day is impossible: a person who gets the notification "Your turn" has already been played for. The rules (`GamePage.kt:378-417`) do not mention it, and nothing says that a move was not made by the person. A table untouched for 7 days is deleted without a word (`home.ts:190`).
**Complete:** in the lobby the host chooses the pace: "Quick: a minute for a turn" or "In your own time: a day for a turn" (default for tables made from a chat). Away is no reason for less time at the slow pace. Before the end a reminder ("Your turn ends in an hour"). A move by the service is marked in the event and shown: "The app played for you" / "… for Contact". Rules and lobby say what happens when time runs out. A table about to be removed tells its people.
**Test:** `api.test.ts`: slow table, person offline, 21 s later still their turn; after a day the service moves and the event carries the mark. `GamesTest`: words on the table.

### F3 "Not sent · Retry" can hang for ever and never says why (small)
**Wrong:** on 400 or 413 the outbox row is deleted and the message marked failed (`core/Engine.kt:299`). `Chats.retry` (`core/Chats.kt:185-189`) sets the message to waiting, but there is no outbox row any more, so it shows a clock for ever. For all other refusals (429, 507) it waits with a clock and no reason. `Bubble.kt:251-254` shows no reason in any case.
**Complete:** keep the row (parked) or build it again on retry; store the reason; a tap on "Not sent" opens a small sheet: the reason in one sentence ("The free service has reached its limit for today. It goes on at 05:30."), "Try again", "Delete". A waiting message that was refused for a limit says so under the clock.
**Test:** service answers 413 once, then accepts: after retry the message arrives (`TalkTest`). 507: the words are on the screen.

### F4 A phone that was removed from the account ends in a dead state (medium)
**Wrong:** `Devices.kt:79` promises "What is already on it is deleted the next time it connects". Nothing deletes: `Accounts.removed()` (`core/Accounts.kt:175-178`) only stops the connection, and the removed phone says "Your messages are still here" (`Notifier.kt:120`). Every time the app comes to the front `App.kt:115-122` connects again, is refused again and shows the notification again. The app shows only "Not connected"; there is no way to link again, to start anew or to erase.
**Complete:** decide one behaviour and say the same on both phones. Suggested: a state "signed out" that is stored; a full page on the removed phone: "This phone was removed from your account on 24 December", buttons "Link it again", "Save a backup of what is here" (if a key exists), "Erase and start new"; no further attempts to connect; the text in Devices changed to what happens. The same page serves when the service no longer knows the account (F9).
**Test:** `MoveTest`: two phones, remove one, it stops, state survives a restart, linking again works. Page in `TourTest`.

### F5 Search inside a hidden chat never finds anything (small)
**Wrong:** the query always contains `h.locked=0` (`core/Db.kt:261-264`), also with a chat given; "Search in this chat" (`Conversation.kt:334-349`) then says "None".
**Complete:** `(h.locked=0 OR :chat IS NOT NULL)`; the global search stays without hidden chats.
**Test:** `TalkTest`: hide the chat, search with and without the chat.

### F6 Hidden chats show up in other places (medium)
**Wrong:** left out of the chat list, the search, forwarding and the text of message notifications, but visible in:
- gallery of all chats from Settings > Storage, photos, files and links (`Db.kt` `gallery`, `linksFlow` without `locked`; `SettingsPage.kt:313`)
- starred messages (`Db.kt:259`, `Collect.kt:64`), all lists (`Collect.kt:101`), scheduled messages (`Db.kt:400`)
- call history and "New call" (`Db.kt:355`, `CallsTab.kt:88-95`), "groups you share" on a person's page (`Info.kt:139`)
- notifications of reactions show the name (`Notifier.kt:110-113`), reminders show the text (`Timers.kt:36-41`)
- a notification or an `open:chat/…` link opens the hidden chat without asking for the code (`Root.kt:130`)
- Android's launcher keeps the chat's shortcut with name and picture (`Notifier.kt:167-170`; never removed when the chat is hidden)
- without a phone lock and without an own code the page of hidden chats opens at once (`ChatList.kt:477`)
**Complete:** one rule in the database queries; the pages show hidden content only after the code, or say "Hidden chats are left out"; opening from outside asks first; hiding removes the shortcut; hiding a chat without any lock offers to set an own code first.
**Test:** one test that hides a chat with a star, a list, a call, a photo, a reaction and a reminder and goes through every query and notification.

### F7 "Online" stays after a person has gone (small)
**Wrong:** going away would be told by `hereIAm(…, online = false)` (`core/Chats.kt:304`), but nobody calls it with `false`. `Inbox.kt:162-164` sets "online" without an end; it is cleared only when the own connection breaks (`Engine.kt:231`). The header shows it (`Conversation.kt:286`), and typing hints are sent on that ground (`Chats.kt:298`).
**Complete:** say "gone" when the app leaves the screen, and let "online" run out after about 90 seconds without a sign, with a renewal while the chat is open; then "last seen at …".
**Test:** `TalkTest.typingAndPresence` extended: the other phone leaves; within the limit "last seen" appears. Also when the other phone dies without a word.

### F8 Failed backups are told only on the backup page (small)
**Wrong:** the daily job writes `backupError` and gives up until the next day (`Backups.kt:44-75`); the text is shown only in `Devices.kt:166`. The settings line still shows the date of the last good one (`SettingsPage.kt:105`). The reminder in the chat list goes away as soon as a key is made (`ChatList.kt:169`, `Devices.kt:220`), also when no folder was ever chosen: the person believes there is a backup.
**Complete:** the reminder stays until the first backup file exists; it returns when the last good one is older than three days or the folder cannot be opened; one quiet notification for this; the settings line turns red with "Not running since 21 December".
**Test:** clock moved by four days and a folder that refuses: line, reminder and notification.

### F9 If the service loses the account, the person loses everything, also with a backup (large)
**Wrong:** restoring needs the old account at the service: when it refuses, everything that was read from the file is erased (`core/Accounts.kt:209-233`, `Archive(e).clear()`). A phone whose account is unknown shows only "The service did not recognise this phone". The engine can move to another address (`Accounts.kt:28`, tested in `MoveTest.kt:89`), but no screen does it and the app refuses invitations that name another address. The documents admit it; for a person it is a loss of all chats.
**Complete:** (a) a backup can always be opened to read, without the service; (b) "Open a new account with these chats": new registration with the old identity key, contacts are told and keep their chat; (c) a new address reaches the app by itself (for example signed in `brand.properties` of an update; the engine part exists) or by a page under Settings > Connection. If (c) is not wanted, remove `moveServer`.
**Test:** service emptied, app opened: page, new registration, message to an old contact arrives in the old chat; restore with no service: chats readable.

### F10 "Ask about your chats" does not read chats; the unread cannot be summed up (medium)
**Wrong:** the page says "It reads your chats here" and the field "Ask about your chats" (`AssistantTab.kt:124,144`), but a question goes to the model without any chat content unless a chat was chosen in that chat's own menu (`AssistantTab.kt:110-115`, `Conversation.kt:300`). The model can only make something up. "Only the unread" exists in the engine (`Assistant.kt:106-116`), and no screen uses it (`AssistantTab.kt:111` always says `false`).
**Complete:** a chip "Which chat?" beside the field; without a choice the app searches the messages by the words of the question (the index exists), gives the best 20 to the model and shows the found messages as sources that can be tapped; nothing found: "I found nothing about this in your chats." In a chat with more than about 20 unread messages an offer "Sum up 43 new messages".
**Test:** `AssistantTest` with a stand-in model: the text handed over contains the right messages, never those of hidden chats; the sources lead to the message.

### F11 Forwarding loses things without a word (small)
**Wrong:** `core/Chats.kt:241-243` leaves out files that are not on this phone; a photo without words is then not sent at all. The page still says "Forwarded to N chats" (`Collect.kt:315-317`).
**Complete:** load missing files first ("Getting 2 photos…"); what cannot be had is named: "1 photo is no longer on any phone and was not forwarded." The count tells what was really sent.
**Test:** `OldFilesTest`: forward a photo that was freed from the phone.

### F12 "Sent" although nobody will ever get it (small)
**Wrong:** when the account no longer exists the service answers `gone`, the receiver is dropped, and an empty sending counts as done (`Engine.kt:343-363`, `319-328`, `cloud/store.ts:647-654`): the message shows "Sent". Messages that a phone does not fetch within 30 days are deleted by the service (`store.ts:9,831`), and the sender's mark stays "Sent" with no word.
**Complete:** gone: the message fails with "This account no longer exists", the chat gets a line and the field is closed. After 30 days without delivery: "Not delivered: the phone was not reached for 30 days", with "Send again".
**Test:** delete the other account, send: failed with reason.

### F13 Trouble on the phone is reported as a network problem (small)
**Wrong:** `explain()` turns every `IOException` into "No connection to the service. Check your network and try again." (`Words.kt:54`): full phone, unreadable file (`Attach.kt:84,107`), video that cannot be converted (`Shrink.kt:38`), backup that cannot be written. A download that fails on a full phone becomes "tap to try again" (`core/Media.kt:202-208`).
**Complete:** own kinds of error for full storage ("This phone is full. Free some space, then try again." with a button to "Free up space"), unreadable file, video. Network words only for network errors.
**Test:** table of errors and words; a file store that refuses to write.

### F14 A damaged database or a full phone ends the app at the start; no migration prepared (medium)
**Wrong:** at the start only `Store.Locked` is caught (`App.kt:93`); everything else ends the app again and again without a screen. The phone's database is version 1 without migrations or a migration test (`core/Db.kt:416`), so the first changed table after the first handed-out APK would do exactly this.
**Complete:** a page "Your chats could not be opened" with the reason, "Try again", "Restore from a backup", "Erase and start new"; a migration test over the stored schema files, run at each build, before 1.0.0 goes out.
**Test:** a broken file and a full disk at the start; `MigrationTestHelper` over `android/core/schemas`.

### F15 A group call cannot be joined later (medium)
**Wrong:** who missed the ring has no way in (`Calls.kt:322-340`; no "Join" anywhere); only somebody inside can ring again (`CallScreen.kt:325`). A group of up to 50 is rung as a whole though six fit (`Calls.kt:151-160, 260`); the seventh gets "The call is full". Nobody can be added to a call between two.
**Complete:** while the call runs, a bar in the group's chat and a line in the Calls tab: "Call going on, 3 people · Join"; for groups over six a choice of whom to ring; "Add somebody" in a call.
**Test:** `CallTest`: third phone offline at the ring, comes online, joins; seventh person sees the bar as "full", not a failed call.

### F16 Calls: refused rights are passed over (small)
**Wrong:** the hint "You missed a call on the lock screen. Allow full-screen calls" (`ChatList.kt:172`) depends on `Settings.missedLocked`, which nothing ever sets (only read, `Settings.kt:33`). Switching the camera on and refusing the right does nothing and says nothing (`CallActivity.kt:98-102`); a video call with the camera refused silently becomes a voice call (`CallScreen.kt:104`); the text about the microphone when answering has no button to the settings (`CallScreen.kt:157`).
**Complete:** set the mark when a call was missed while locked without that right; "Android is not allowing the camera" with "Open settings"; "Calling without your picture" in a sentence.
**Test:** `CallTest`/`TourTest` with refused rights.

### F17 The Hints switch has no effect when the host plays the plain rules (small)
**Wrong:** the service sends `danger`/`catches` and `risk` only with the twist (`cloud/games/ludo.ts:456`, `beads.ts:169`), but the switch is offered in the lobby and the menu all the same (`GamePage.kt:135,232-235`). Hushword is not affected: its tables always have the twist.
**Complete:** the owner's rule is that hints are personal and off when new: send the facts always and let the personal switch alone decide.
**Test:** `ludo.test.ts`, `beads.test.ts` without twist; `GamesTest`: plain rules, hints on: the mark is visible; hints off: it is not.

### F18 Games and scores say "nothing here" when offline or still loading (medium)
**Wrong:** tables live only in memory, errors are swallowed (`Tables.kt:17-35`); after a start without network the Play page shows "Start a game with people you know" as if there were no games (`PlayTab.kt:87-107`). Head to head: `scores()` without an answer becomes "No games yet" / "Not played yet" (`Duel.kt:181, 536, 564, 581`).
**Complete:** keep the last known tables and scores on the phone; show them with "Not connected. As of 14:20"; first load with a skeleton; failure with "Try again".
**Test:** `GamesTest`: table exists, service away, app started anew: table is listed, marked offline.

### F19 Live location stops without a word (medium)
**Wrong:** shares are kept only in memory, the service is not restarted (`PlaceService.kt:52-83`, `START_NOT_STICKY`); when Android ends the process, the others go on seeing "Live" with an old position. Location switched off in Android is ignored; if the foreground service cannot start, the share looks started (`PlaceService.kt` catch with `stopSelf()`).
**Complete:** shares stored in the database; after a start they go on or end properly; the receiver shows "Last position 12 minutes ago" when nothing new came for two minutes; the sender gets "Your location is switched off" and "Sharing has stopped".
**Test:** engine test for stored shares and for the age at the receiver.

### F20 Voice to text uses the wrong language (small)
**Wrong:** the language is taken from the answer language of the assistant (`Assistant.kt:137`): a Tamil message with the assistant set to English gives nonsense, and the other way round. No choice at the message. Dictation replaces what was already typed (`AssistantTab.kt:144`). Without Android 13 the button is just absent.
**Complete:** language remembered for each person (first guess: the script of their messages), "In Tamil / In English" under the written text to do it again; dictation adds to the text; under Settings a line "This phone cannot turn voice into text".
**Test:** the choice of language as a pure function; the field keeps its text.

### F21 The language model never leaves the memory (small)
**Wrong:** `Assistant.sleep()` is called only when the assistant is switched off (`Assistant.kt:53`); there is no `onTrimMemory` anywhere. 343 MB or 2.5 GB stay after one question, and smart replies wake it in every chat.
**Complete:** close it after two minutes without use, at once when Android asks for memory and when a call starts; wake it again on demand. The owner asked for "less resources"; this is the largest single item.
**Test:** stand-in brain: closed after the time, closed on `TRIM_MEMORY`.

### F22 The model download stops when the app is left (medium)
**Wrong:** it runs in the app's own scope (`Assistant.kt:69-80`): no notification, no background work; Android ends it with the process, and it does not go on until somebody presses again. The text says "You can go on using the app while it loads".
**Complete:** WorkManager with a foreground notification (share, cancel), Wi-Fi rule, goes on after a break or restart (the resuming itself exists and is tested).
**Test:** `WorkManager` test: process gone, job goes on from the same byte.

### F23 Sending a video: no share, no cancel (medium)
**Wrong:** "Making the video smaller…" with no progress; back is blocked while it runs (`Send.kt:113,118`); `Shrink.busy` (`Shrink.kt:29`) is read by nobody. For a long video the person is locked in for minutes.
**Complete:** the message appears in the chat at once with the share on its picture and a cross to cancel; conversion in the background; the page closes.
**Test:** cancel in the middle leaves no file and no message.

### F24 Voice messages can only be made by holding the finger (small)
**Wrong:** the button has only a touch gesture and the description "Hold to record a voice message", no action that TalkBack, a switch or a keyboard could trigger (`Composer.kt:255, 326-343`).
**Complete:** a tap starts locked recording with "Send" and "Delete" as buttons; holding stays; actions with names for the screen reader.
**Test:** semantics test: click action exists and starts recording.

### F25 No invitation into a group (medium)
**Wrong:** `Page.Invite(group)` has a parameter that is ignored (`Nav.kt:32`, `Root.kt:181`). A group takes only people one is already connected with (`core/Chats.kt:420, 462`); everybody else needs a personal invitation first, then an admin must add them.
**Complete:** "Invite with a code" on the group page: the invitation names the group; who opens it is connected with the inviter and asks to join; an admin says yes. Or drop the parameter and offer the two steps as one flow.
**Test:** three phones: the third joins through the group code.

### F26 The second phone knows little (medium)
**Wrong:** stars, pinned chats, mutes, folders, archive, hidden chats, colours, labels, notes and favourites are not passed to the other phones of the account (`core/Chats.kt:233, 320, 341, 353`). A chat hidden on one phone is open on the other, and no text says so.
**Complete:** one kind of message "chat settings" to the own phones, sent on change and once after linking; the last change wins. Until then a sentence on the page "Link a device".
**Test:** `MoveTest`: two phones, change on one, state on the other.

### F27 Link previews have no picture (small)
**Wrong:** the field `LinkCard.image` exists (`Content.kt:48`), is never filled (`WebCard.kt:40`) and never drawn (`Bubble.kt:411-420`).
**Complete:** the sender's phone fetches the page's picture (at most 1 MB, made small), sends it as an encrypted file; the bubble shows it; the same privacy switch. Or remove the field.
**Test:** local web page with a picture; size limit; switch off means no request.

### F28 Notifications promise more than they do (small)
**Wrong:** the channel says "contact requests and new status" (`Notifier.kt:64`), but `Event.Story` (`Inbox.kt:180`) has no handler. Reminders are marked done before they are shown (`Timers.kt:39`): with notifications refused they are lost. The switch "Notifications" off does not hold them back (`Timers.remind` does not look at it).
**Complete:** a quiet notification for a status of favourites, or the word removed; a reminder that could not be shown stays and appears in the app at the next opening ("2 reminders while you were away").
**Test:** due reminder with notifications refused: still there.

### F29 Nothing says that the relay for calls is missing or used up (small)
**Wrong:** without the owner's two secrets, or after 300 grants in a month (`cloud/turn.ts:50`), calls use only the direct way and may end with "The phones could not reach each other" (`Calls.kt:196`). Only with "Hide my internet address" the reason is given. The owner must also act: two free secrets, see the guide.
**Complete:** the end screen: "These two networks do not let the phones reach each other. Try Wi-Fi on one side."; the calls page in the settings shows whether a relay is there; `deploy.mjs` checks the two secrets with one request.
**Test:** the reason in `CallTest` with an address answer without relay.

### F30 Games: short ways that lead nowhere special (small)
**Wrong:** "Play" on a person's page and "Play a game together" in a call only open the Play tab (`Info.kt:115`, `CallScreen.kt:324`), although `Page.NewGame(kind, chat)` exists. Only the host can start another round; the others cannot ask (`GamePage.kt:261, 280`). In Bazaar the trade sheet closes at every change of the table while one is still choosing (`Bazaar.kt:200`, `remember(t.rev)`).
**Complete:** both ways open a choice of the five games for this chat and post the invitation; "Ask for another round" for the others; the trade draft stays until it is impossible, then says why.
**Test:** `GamesTest`: from a person to a table in two taps; draft survives another player's move.

### F31 A refused upload without a message is silent (small)
**Wrong:** profile pictures, group pictures and status go through the same queue; a refusal (413, 507) parks the row for ever and marks only messages (`core/Media.kt:76-81`). The own phone shows the new picture, nobody else gets it. Suspected: after a 5xx answer while connected nothing tries again until the next message or connection (`Media.kt:78`).
**Complete:** the reason on the profile, group or status page with "Try again"; a new try after some minutes.
**Test:** 507 for a profile picture.

### F32 Small things (small, together)
- Vault folders cannot be renamed (`VaultPage.kt:310`).
- Files that cannot be read are dropped from the sending page without a word (`Send.kt:105`).
- "Save" and "Share" in the viewer do nothing visible while the picture is not loaded (`Viewer.kt:118-119`).
- Backup files end with `.relaybackup`, an old internal name (`Backups.kt:36`).
- The shortcut category for sharing has no matching entry in the manifest, so chats do not appear in Android's share sheet (`Notifier.kt:169`).
- The 15-minute limit for editing is only in the menu; the engine accepts and applies later edits (`Chats.kt:191`, `Inbox.kt:141`).
- Suspected: "Open a picture" of a code reads it in full size on the main thread (`Codes.kt:98-102`); a call in a group where one is alone fails with general words (`Calls.kt:153`); the safety page shows a spinner for ever when no key is known (`Info.kt:392, 410`).

### F33 Behaviour without any automatic test (medium)
No test for: mute, archive, folders, hidden chats; receipts, typing and last seen switched off; notifications (content, privacy, reply, mark as read); refused permissions; reminders; the daily backup; link previews; recording and playing voice; preparing photos and videos; picture in picture; photos, documents, export and automatic lock in the vault; temporary groups; screenshot block; activity recreated; phone database upgrade. No figures for start time, memory and battery ("lighter" can then not be shown). Tests run on the JVM only, none on a device.

### F34 Documents to put right (small)
Model licences and the ten cost points for each dependency (lines 326-337, 436); everything in part 3.

## 3. Where documents claim something that is not so

| Where | Claim | What is so | Now |
|---|---|---|---|
| `CHECKLIST.md:19` | online and last seen: built yes, tested yes | going away is never told (F7); the test checks only arriving | already right: going away is told and tested (`TalkTest`) |
| `CHECKLIST.md:18` | search: yes, yes, yes | not in hidden chats (F5) | already right: search in a hidden chat finds |
| `CHECKLIST.md:20` | "mute only in tests and the page tour" | no test mutes a chat; archive and folders have none either | put right (CHECKLIST.md:20) |
| `CHECKLIST.md:28` | notifications: built yes | status is promised and never comes (F28) | already right: a status notification exists |
| `CHECKLIST.md:42,43` | tested: no | correct, but line 123 calls the same things "ok" | already right: line 123 "ok" means the code has it (line 118) |
| `CHECKLIST.md:60` | "photos and documents in `VaultTest`" | `VaultTest` has one test, with a note only | put right (CHECKLIST.md:60) |
| `CHECKLIST.md:71` | questions: built yes | without a chosen chat the model gets no messages (F10) | not looked at: assistant, changed elsewhere |
| `CHECKLIST.md:80` | "turns … saved games" yes | nothing says that the service plays for people after 60 or 20 seconds (F2); "only tables with two or more people have a time limit" is the only hint | put right (CHECKLIST.md:80); GAMES_PROTOCOL.md:27 |
| `CHECKLIST.md:81` | "the call screen offers Play a game together" | it only opens the Play tab | already right: the call screen now asks everybody in the call to sit down |
| `CHECKLIST.md:88` | temporary chats and reminders "in tests" | no such test; pages only | put right (CHECKLIST.md:88) |
| `CHECKLIST.md:89` | several phones: built yes | most chat settings are not passed on (F26); a removed phone is a dead end (F4) | already right: chat settings are passed on; a removed phone has its own page |
| `CHECKLIST.md:122-131` | the requirement lines "ok" | see the "half" rows of part 1: 101, 106-108, 110, 113, 115, 116, 118, 120, 132, 135, 141, 161, 165, 209, 210, 214, 243, 263, 265, 267, 269, 270 | already right: the parts named are now in the code (assistant lines not looked at) |
| `CHECKLIST.md:136` | `scripts/setup` "exists, not run" | so the single command is unproven; no workflow runs it | already right: the line says "part" and claims no run |
| `CHECKLIST.md:139` | lint and osv-scanner "never run on GitHub" | line 110 says all green on GitHub on 24 December | already right: both lines say they passed |
| `CHECKLIST.md:145-149` | known faults: three | F2 to F8 and F11 to F19 are missing | put right (CHECKLIST.md:147); F2 to F8 and F11 to F19 are repaired in the code, so not listed |
| `CHECKLIST.md:172-178` | test table | leaves out `LockTest`, `SoundsTest`, `DuelLooksTest` | already right: the table comes from a script |
| `PRODUCT_SPECIFICATION.md:24` | editing for 24 hours | 15 minutes (`Conversation.kt:421`) | already right: the code now allows 24 hours |
| `PRODUCT_SPECIFICATION.md:22`, `SECURITY_ARCHITECTURE.md:44`, `THREAT_MODEL.md` no. 23 | 5 new accounts per address and day | 20 (`wrangler.jsonc:20`) | put right (PRODUCT_SPECIFICATION.md:22); the other two already right |
| `PRODUCT_SPECIFICATION.md:26` | link previews "off with one switch" | off when the app is new; must be switched on | put right (PRODUCT_SPECIFICATION.md:26) |
| `DEPLOYMENT_GUIDE.md` settings table | `ACCOUNT_CEILING` 500, `MAX_BLOB_MB` 25 | 2,000 and 100 (`wrangler.jsonc:18,21`); `cloud/README.md:88` also says 500 | already right |
| `TESTING_STRATEGY.md`, `DEVELOPMENT_SETUP.md`, `cloud/README.md:124` | 98 service tests | the checklist says 127 | already right: counted by script |
| `TESTING_STRATEGY.md` "Database" | "schema files are compared at each build" | they are only uploaded (`build.yml:59`); nothing compares | already right: says the files are kept as evidence |
| `DEVELOPMENT_SETUP.md`, `IMPLEMENTATION_ROADMAP.md` 6a | deployment only rehearsed against a pretend Cloudflare | the guide and the checklist say it runs since 24 December | already right; the same claim in cloud/README.md:118 put right |
| `IMPLEMENTATION_ROADMAP.md` 4 | "Screens for everything the engine can do: done" | `moveServer`, the summary of unread, "gone" of presence, a group invitation have none | already right: the screens exist or the function is gone; "Later" list put right (IMPLEMENTATION_ROADMAP.md:19) |
| `README.md` | "The product name (still to be chosen)" | chosen | already right: says Wagtongue |
| App, `PlayTab.kt:107`, and the site | "in their own time" | 60 seconds (F2) | already right: the app now says a turn can take up to a day, the site no longer says it |
| App, `Devices.kt:79` | deleted at the next connection | nothing is deleted (F4) | already right: the words now match what happens |
| App, `AssistantTab.kt:124,144` | reads your chats, "Ask about your chats" | not without a chosen chat (F10) | not looked at: assistant, changed elsewhere |
| App, `Notifier.kt:64` | "new status" | no such notification | already right: the notification exists |
| Service page `cloud/page.ts` | "This private server is running" | there is no private server any more | already right: the words are gone |

Not checked: anything that needs running (builds, tests, the real service, GitHub, a phone), the pictures of the site one by one, the look of the pages, the inner rules of Shades and Bazaar beyond the names of their tests.
