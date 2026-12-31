# Product specification

A private messenger for people who know each other: family, friends, a club. Nobody hosts a server: the app uses one small service on a free cloud plan, deployed once by the Maintainer. Free of cost, without adverts.

## Promises

1. Nobody but the people in a chat can read or hear it, not even the Maintainer or Cloudflare.
2. It costs nothing, now and later. On the free plan the limits stop the service until 00:00 UTC instead of charging.
3. Nothing leaves the phone without a reason that the app names.
4. It says honestly what it cannot do.

## People

| Role | Wants |
|---|---|
| Maintainer | deploy the service once with a free account, then rarely look at it |
| Local User | write, call, share and play as in any good messenger |
| Guest | install the app, choose a name and a handle, and be in; no phone number, e-mail, password or invitation |

## What it does

**Joining.** Install, choose a name, a handle and a hand-drawn mark, done. The phone does a short proof of work in the background. A friend invitation (link or QR code) connects two people. Ways in: a new account, a backup file with the recovery key, the copy at Blomp, in the person's own Google Drive, or in another cloud of theirs (WebDAV), with its code of six digits, or a second phone. At most 2,000 accounts and 20 new ones per internet address and day.

**Chats.** One to one and groups up to 100 people. Text with *bold*, _slanted_, ~struck~ and `code`, quotes and lists; a sign that a voice message was played; words of one's own with a forward; polls with an end; leaving a group quietly; calling back from the chat; replies, reactions, editing (24 hours, earlier versions visible), deleting for yourself or for all, forwarding, mentions, pins, stars, search in all chats, drafts, folders, archive, mute, locked chats, disappearing messages, temporary groups, reminders, and messages scheduled for later (sent by the phone itself, so the phone must be on at that time; see ARCHITECTURE). Receipts, typing and "last seen" can each be switched off.

**Sending.** One sheet with twelve kinds: gallery, camera, document, location, contact card, audio file, poll, event (with answers), sticker, drawing, list, game. Photos with cropping, turning and drawing; videos; voice messages with waveform, speeds and text (written on the phone, in Tamil, English or both, after the language was fetched once); view once; best quality or small; galleries for each chat; files up to 2 GB (above 100 MB straight from phone to phone, while both are there); photos, videos and files of any age: they stay on the phones, and a phone that no longer has one gets it from another phone of the same chat as soon as that is online; link previews that the sender's phone makes, off until switched on in Settings.

**Together.** Polls, shared lists that become a journal with photos, videos and words, events with answers, contact cards, stickers and drawings, a place or live location on an OpenStreetMap picture with place search (setting "Maps", on by default; OpenStreetMap then sees the map area and the phone's internet address), status for 24 hours with a choice of who sees it.

**Calls.** Voice up to 32 people, video up to 8 (6 and 4 while somebody in the call has version 1.1.0 or older). Two phones of a larger call that cannot reach each other are connected through a third one in it, which can read nothing. Whoever is in a call can record it on their own phone (off as delivered); the app does not tell the others. Sharing the screen, switch camera, mute, speaker/earpiece/headset/Bluetooth, small window over other apps, on the lock screen, call quality, reconnection, history, "hide my internet address". Who cannot speak writes: the words stand in the call and in the chat.

**Notes to oneself.** A place of its own for notes, with tags; one touch ties a note off, another opens it again.

**Games.** Hushword (find a hidden word of five letters, all at the same time, 1 to 6 people; a game is four words, one after the other, with points for each letter, place and word; two or more share the rows, see each other type letter by letter, and the points go to whoever is first), Beadfall (four in a line, 2 people), Homeward (a race home, 2 to 4), Shades (a card game with the classic deck of 108, 2 to 6; cards are drawn and turns go on by themselves; whoever makes the table can add new cards: X-ray turns one card of another hand to whoever played it, Gift moves a card, Trade swaps two hands), Rosewood (carrom: a striker flicked like a sling, coins into four corners, 2 to 4), Hemline (dots and boxes on cloth, 2 to 4; three patches of gold thread count three), Twofold (turn two folded cloths and find those that belong together, 1 to 6; the phone keeps the own best alone). Every game has a twist that the host can switch off. Hushword, Beadfall, Homeward, Rosewood, Hemline and Twofold have hints: off when the app is new, turned on by each person for themselves (in the lobby, in the game's menu or in the settings), shown only on that phone. For every game and every two people the service keeps a head-to-head score, which is part of the end of a game, of the lobby and of a page of its own. With computer players; during a call too. The service rolls and shuffles, and keeps the game when phones go away.

**Waking each other up.** In a chat of two, one person asks whether they may wake the other: a time, once, daily or on some days, by the clock of the one who sleeps; bells like a call, gentle bells, a recorded voice, or words. Nothing rings without a yes; it can be given once, or always for this person, and taken back at any time, also while it rings. The phone of the one who sleeps rings by itself: without the internet, in deep sleep, after a restart, and before the first unlocking (then only the time is known). It rings up to three rounds of a minute, louder each time. "I am coming" leads to "Are you awake?" with a few minutes more, at most five times. The phone says it aloud with its own offline voice, and reads the words out, unless that is switched off. After "I am awake" it asks "Are you standing up?"; who still lies there gets a climbing tune for twenty seconds. The other one sees how it went. A list for the morning is shown to them only if the sleeper wishes. Note to self has the same for oneself. The answer may be spoken in Tamil or English: off until switched on, understood on the phone, not kept.

**Between two people.** A page of every chat of two. Good morning and good night by themselves, once both have turned it on, at a time and with words of one's own; not when somebody has already written. "I could use some support": one touch without a word, the thread glows for this one person for a day at most, and they can answer "I am here". Thank-you patches on a cloth both see. A good time to call, guessed on the phone from when both were here. In the chat: "I answer later" as a sign the other one sees, and, while a question is typed, a quiet line to the day it was asked before.

**The listening room.** Two people hear one sound file at the same moment: play, pause, place and next track are kept together over encrypted messages, by the clock of the service. Nothing plays before one has come in. In a call with each other it plays beside the voices and is never sent with them; any other call pauses it. A room plays sound files that one of the two has. Both can add songs to one queue, move them and take them out; repeat, mixing and the queue of last time are there. Six signs and up to forty letters fly over the picture on both phones and are kept nowhere; nobody can send many at once. An app from 1.9.0 to 1.9.2 on the other side hears one song after the other.

**A small game without a clock.** Word chain: each word begins with the last letter of the one before; English from the app's own list (words of 4 to 6 letters), or free words in any language, with letters counted as a reader counts them.

**SOS.** Up to 5 people, up to 300 letters, 10 seconds to take it back; the place never, once, for 1 hour or for 8 hours (15 minutes with a nearly empty battery). A tile, a widget, or volume down held for three seconds while the app is open: Android gives no app the power button. Kept without a network and sent later. It does not replace 112.

**A status for one person, then and now.** A status goes to all contacts, all except some, only some, or exactly one person. Old profile pictures, one's own and those of contacts who allow it, with a bead that weaves one into the other; at most 36 of one's own and 12 of each contact, counted in the storage page.

**Reading a call.** Captions in a call between two, in Tamil or English, made on the phone that reads from the voice that arrives, never from its microphone. They begin only after the other phone has shown that they are on. They end with a hold, a third person, a nearly empty battery or too little memory.

**On foot.** Steps, distance, calories and time by day, week, month and year, from the phone's own step counter; cards to share. Nobody else sees them. Off until switched on.

**On another call.** Contacts can see that somebody is speaking in another call, never with whom or in which app. Off until switched on.

**Assistant.** Sums up chats, translates between English, Tamil and Tanglish, rewrites, explains, writes down voice. One can speak to it in English, Tamil or Tanglish; the words grow in the field, can be changed, taken back, and are sent only by a touch. Questions about chats are answered without a model. Runs on the phone with the phone's own or a downloaded model. Off until switched on. Apart from it, and on for everybody without a model: **suggested words**, up to three sentences this person usually writes to this one, as an answer or at this time of the day; learned by counting on the phone only.

**New versions.** The app looks at its own releases every few hours, fetches a new version over Wi-Fi, checks its size, SHA-256 and signature, and hands it to Android while nobody uses the app. Looking, fetching, mobile data and installing can each be switched. Android has to allow it once; before Android 12 it asks each time. Chats, settings and permissions stay.

**Vault.** Photos, videos, documents and notes behind an own PIN and optional fingerprint, folders, import and export, second PIN, hidden from the menu on request.

**Sounds.** Eight voices made for the app (Loom, Wagtail, Bamboo, Rain, Pot, Tines, Glass, Hush), each with a sound for messages and a ringtone, chosen in a carousel whose instruments move with the sound. Messages, groups and calls each have their own choice: a voice, the phone's own sound or ringtone, any sound on the phone, or silence.

**Safety.** App lock with the phone's own lock or a code of the app's own, fingerprint for both, blocked screenshots, private notifications, safety numbers, blocking, message requests, devices list, encrypted automatic backup with a recovery key, into a folder, Blomp (then the chats can lie in Google Drive as well), the person's own Google Drive, or another cloud of theirs (WebDAV).

**Comfort.** Light, dark and black; text size; less movement; tablets and foldables; TalkBack; bubbles that read well in Tamil and English.

## What it does not do

| Not | Because |
|---|---|
| Phone-number lookup | no numbers, no address book upload |
| A server of your own | the service is deployed once by the Maintainer; the app has one address built in |
| Messages scheduled by the service | the phone sends them; the service never holds content for later |
| Web, desktop, iPhone | the requirements ask for Android |
| Public channels, strangers, bots | a private circle |
| Calls with more than 32 people, or 8 with video | they would need a media server |
| Every call between two strict mobile networks | they go through a free relay with a limit for each month; when it is used up or does not answer, such a call may fail |
| Cloud assistant | cost and privacy |

## Quality goals

| | Goal |
|---|---|
| Size of the app | under 50 MB (64-bit ARM); the build fails above it |
| Start to chat list | under 1.5 s on a current phone |
| Message on screen after tapping send | at once; delivered in under a second when both are connected |
| Long chats | smooth with 100 000 messages (loaded in pages) |
| Accessibility | contrast AA, touch targets 48 dp, text up to 200 % |
