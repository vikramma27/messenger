# Product specification

A private messenger for a circle of people who know each other: family, friends, a club. One of them runs the server. Free of cost, without adverts, without a company in between.

## Promises

1. Nobody but the people in a chat can read or hear it, not even the person who runs the server.
2. It costs nothing, now and later.
3. Nothing leaves the phone without a reason that the app names.
4. It says honestly what it cannot do.

## People

| Role | Wants |
|---|---|
| Host | set up a server once, invite people, never think about it again |
| Member | write, call, share and play as in any good messenger |
| Guest | join with one scan, without phone number and email |

## What it does

**Joining.** Scan or open an invitation, choose a name, allow what you want, done. Three ways in: new account, backup with recovery key, second phone.

**Chats.** One to one and groups up to 50 people. Text with *bold*, _italic_, ~struck~, `code` and spoilers; replies, reactions, editing (24 hours, earlier versions visible), deleting for yourself or for all, forwarding, mentions, pins, stars, search in all chats, drafts, folders, archive, mute, locked chats, disappearing messages, temporary groups, reminders. Receipts, typing and "last seen" can each be switched off.

**Media.** Photos with cropping, turning and drawing; videos; documents; voice messages with waveform, speeds and text (where Android can do it); view once; best quality or small; galleries for each chat; link previews that the sender's phone makes, off with one switch.

**Together.** Polls, shared lists, one-time or live place, status for 24 hours with a choice of who sees it.

**Calls.** Voice up to 6 people, video up to 4. Switch camera, mute, speaker/earpiece/headset/Bluetooth, small window over other apps, on the lock screen, call quality, reconnection, history, "hide my internet address".

**Games.** Homeward (a race home), Shades (a card game), Bazaar (a trading game). Homeward for 2 to 4, the others for 2 to 6 people; with computer players; during a call too. The server rolls and shuffles, and keeps the game when phones go away.

**Assistant.** Sums up chats, translates between English, Tamil and Tanglish, rewrites, explains, suggests replies, writes down voice. Runs on the phone with the phone's own or a downloaded model. Off until switched on.

**Vault.** Photos, videos, documents and notes behind an own PIN and optional fingerprint, folders, import and export, second PIN, hidden from the menu on request.

**Safety.** App lock, blocked screenshots, private notifications, safety numbers, blocking, message requests, devices list, encrypted automatic backup with a recovery key.

**Comfort.** Light, dark and black; text size; less movement; tablets and foldables; TalkBack; bubbles that read well in Tamil and English.

## What it does not do

| Not | Because |
|---|---|
| Phone-number lookup | no numbers, no address book upload |
| Web, desktop, iPhone | the requirements ask for Android |
| Public channels, strangers, bots | a private circle |
| Calls with more than 6 people | they would need a media server |
| Cloud assistant | cost and privacy |

## Quality goals

| | Goal |
|---|---|
| Size of the app | under 30 MB (64-bit ARM) |
| Start to chat list | under 1.5 s on a current phone |
| Message on screen after tapping send | at once; delivered in under a second when both are connected |
| Long chats | smooth with 100 000 messages (loaded in pages) |
| Accessibility | contrast AA, touch targets 48 dp, text up to 200 % |
