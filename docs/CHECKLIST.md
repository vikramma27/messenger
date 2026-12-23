# Checklist

Updated with every step of the work. Three columns, because they are different things:

- **Built**: the code is there and compiles.
- **Tested**: an automatic test covers it and passed in the last run (see [Test status](#test-status)).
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
| Media, documents, voice messages | yes | part | no | sending is tested, recording needs a phone |
| Link previews | yes | part | no | made by the sender's phone |
| Pages for long chats, offline queue | yes | yes | no | |
| Notifications | yes | no | no | needs a phone |
| Encrypted backup and restore | yes | yes | no | |

## Calls

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Voice, video, groups | yes | part | no | who rings whom is tested with simulated media; sound and picture need phones |
| Incoming and outgoing screens, history, duration | yes | part | no | |
| Microphone, camera, speaker, Bluetooth | yes | no | no | needs a phone |
| Call quality, reconnection | yes | part | no | reconnection logic has tests |
| Picture in picture, background, notifications, system integration | yes | no | no | needs a phone |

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
| Voice to text | yes | no | no | needs a phone |
| Models can be replaced | yes | yes | no | download, checksum, removal |

## Games

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Homeward, Shades, Bazaar: rules | yes | yes | no | on the server |
| Rooms, invitations, turns, reconnection, saved games | yes | part | no | server tested, screens not yet |
| Chat and calls during a game | yes | no | no | |

## More

| | Built | Tested | Seen | Note |
|---|---|---|---|---|
| Contact labels, notification choices, status, galleries | yes | part | no | |
| Polls, shared lists, places, temporary chats, reminders | yes | part | no | |
| Several phones for one account | yes | yes | no | |
| Server moves to a new address | yes | part | no | |
| Tablets and foldables | yes | no | no | two panes on wide screens |
| Accessibility: TalkBack, large text | yes | no | no | |

## Delivery

| | State |
|---|---|
| Release build under 30 MB | not built yet |
| Signing key | not made yet |
| Installers for Windows, Linux, Docker | written, not tried |
| Build server | written, never run |
| Website | in work |
| Product name | open |

## Known faults

None known that is not listed as untested above.

## Limits that stay

- Nobody outside has audited the app.
- The server sees who writes to whom and when, and the moves in games.
- Somebody who holds the unlocked phone sees what its owner sees.
- Deleting for all and view once depend on the other phone playing along.
- Overwriting deleted data does not reach every copy a flash memory may keep; the encryption key does.
- With no push service, a phone that is not connected gets messages after up to 15 minutes.
- Google's library for the phone's own language model is not open source; `-PphoneAi=false` builds without it.

## Test status

Local runs so far:

| Suite | Tests | Last result |
|---|---|---|
| Server | 64 | passed before the last small change, to be run again |
| Engine: moving, backup, second phone, new server address | 5 | 5 passed |
| Engine: everything else | 21 | passed before the last changes, to be run again |
| Assistant | 5 | 5 passed |
| Calls | 11 | 9 passed, 2 failed: one fault in the app (answering was reported twice), one in the test; both changed, to be run again |
| Page tour: first start | 1 | failed, the test left out the handle; changed, to be run again |
| Page tour: every page in light, dark, on a tablet, with large text | 4 | to be run |
| Vault screens | 1 | failed at the second PIN, most likely because a short message lay over the button; app changed, to be run again |
| Games screens | 4 | to be run |
