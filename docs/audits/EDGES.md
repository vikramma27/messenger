# Edge cases: every feature, every rare situation

The rule (owner, 25 December 2026): every feature is tried in all its edge cases and rare situations, each one is triggered and tested, and what
goes wrong is repaired. It holds until the app is finished.

**2932 cases, 3 of them open.**

| List | What it covers | Cases | Open |
|---|---|---|---|
| EDGES-BIGCALLS.md | a weak line in a call, video only on Wi-Fi, relays | 162 | 0 |
| EDGES-CALLS.md | calls, notifications, sounds, background, permissions, app lock | 97 | 0 |
| EDGES-CHAT.md | writing, sending, changing, deleting, search, planned messages, polls | 92 | 0 |
| EDGES-CHATFOUR.md | a call asks first, the notes of calls, the key that sends, reactions nobody misses | 42 | 0 |
| EDGES-CHATFILM.md | how a chat moves: sending, arriving, holding, reactions, deleting, pictures, time, sheets | 60 | 0 |
| EDGES-CLOUD.md | the copy in the person's own Google Drive | 37 | 0 |
| EDGES-BLOMP.md | the copy at Blomp, and the chats at a second place | 29 | 0 |
| EDGES-FOURWORDS.md | Hushword together: four words, one after the other | 94 | 0 |
| EDGES-GAMES.md | games, alone, with others and in a call | 166 | 0 |
| EDGES-HEMLINE.md | Hemline: dots and boxes on cloth | 64 | 0 |
| EDGES-MEDIA.md | camera, photos, videos, files, status, location, vault, backup, sharing | 89 | 0 |
| EDGES-NOTES.md | notes to oneself: the cloth, tags, what is done | 20 | 0 |
| EDGES-NUMBERS.md | the owner's numbers: counting, the private link, the page | 31 | 0 |
| EDGES-PAGES.md | voice messages and music, notes, lists, reminders, sharing, assistant, viewer, sounds, wallpapers, linked phones | 117 | 0 |
| EDGES-PEOPLE.md | the start, contacts, groups, several phones, settings, assistant | 86 | 0 |
| EDGES-PHOTOS.md | photos, videos and contacts: choosing, sending, saving, the large look | 51 | 0 |
| EDGES-PLACES.md | the large movements of the places: cloth, opening, turning room, rows that become pages | 41 | 0 |
| EDGES-GRAVITY.md | Gravity: a sky to throw things into, its tasks, sending it, and the page of the worlds | 54 | 0 |
| EDGES-PLAY.md | a game in the chat of two people: the word chain | 27 | 0 |
| EDGES-POINTS.md | the second cloud, greetings with the sun, thank-yous counted, who sees when I was here, battery help, four words, new words | 63 | 0 |
| EDGES-RECORDING.md | recording calls: file, sound, picture, when, the place for them | 66 | 0 |
| EDGES-REVIEW.md | what a second reading of the whole app found | 239 | 3 |
| EDGES-ROSEWOOD.md | Rosewood: carrom on a polished board | 80 | 0 |
| EDGES-SERVICE.md | the service, the invitation page, the website | 70 | 0 |
| EDGES-TWOFOLD.md | the game Twofold: its secret, its lock, the hand, the table | 62 | 0 |
| EDGES-WALK.md | steps, distance and calories: counting, time, the views, cards, the invitation | 45 | 0 |
| EDGES-MOMENTS.md | the last seconds, the living score and the end, in every game | 105 | 0 |
| EDGES-SMALL.md | calling back, played, words with a forward, the bar for bold, leaving quietly, polls with an end, the thread through Settings, profile and details | 51 | 0 |
| EDGES-BIGGROUPS.md | groups of up to a hundred people, and apps from before | 23 | 0 |
| EDGES-BIGFILES.md | room on the phone, and large files from phone to phone | 76 | 0 |
| EDGES-OWNTIME.md | our own windows: day and time, sliders, menus, notices, sounds of the phone, passing on, saving | 65 | 0 |
| EDGES-OWNNOTES.md | Notifications in the app's own look | 64 | 0 |
| EDGES-SOUND.md | how loud the app is, and the lock of the assistant | 36 | 0 |
| EDGES-REPLIES.md | suggested words: answers, habits, places, the offer | 59 | 0 |
| EDGES-STICKERS.md | our own stickers, the shelf, the free sets, what is brought in | 51 | 0 |
| EDGES-ROOM.md | the listening room | 26 | 0 |
| EDGES-LISTEN.md | the queue of the listening room, and speech to text | 48 | 0 |
| EDGES-NEAR.md | between two people, and new versions of the app | 29 | 0 |
| EDGES-VOICE.md | less noise in voice messages, captions in calls | 30 | 0 |
| EDGES-ONEPERSON.md | a status for one person, then and now | 32 | 0 |
| EDGES-SOS.md | the silent SOS: pressing, taking back, what the others see | 35 | 0 |
| EDGES-SHAPES.md | shapes of sound: hearing, the looks, no flashing, the video, giving everything back | 48 | 0 |
| EDGES-THREAD.md | a countdown with a knot for each day | 58 | 0 |
| EDGES-GARDEN.md | the small garden: its life, the hand in it, keeping and sending | 44 | 0 |
| EDGES-TOLD.md | reminders and wake-ups report back to the one who set them | 18 | 0 |
| EDGES-ATLAS.md | the atlas of history: wheel, map, cards, side by side, guessing | 50 | 0 |

## What closes a case

- A test that triggers it, named in the row, or a step on the virtual phone (`module:step`, files in `scripts/device`).
- `PHONE:` with the reason, when only a real phone can show it. `CANNOT:` with the reason, when it cannot be triggered at all.
- Reading the code closes nothing. `scripts/checks/edge_cases.py` counts, and it fails when a named test is gone or the numbers above are not true.

## The situations each feature is held against

1. Normal use, from start to end. 2. Nothing there yet, one, very many. 3. Very long, very short, other scripts, emoji, only spaces. 4. The same thing
twice at once, by a double touch or from two phones. 5. Taken back or left half way. 6. No network, and network lost half way. 7. The app is ended
half way; the phone restarts. 8. A permission is refused, or taken away later. 9. The storage is full. 10. The other person has blocked, left, deleted
the account, or has an older app. 11. A second phone on the same account. 12. The clock or the time zone changes, daylight saving. 13. Large text,
small phone, tablet, turned, half a screen. 14. Screen reader. 15. Dark, and movement switched off. 16. A call, a lock or a notification comes in
between. 17. Limits: size, number, time. 18. Damaged or foreign data.

A new or changed feature brings its cases and their tests along. A test that fails now and then is a fault until its cause is known.
