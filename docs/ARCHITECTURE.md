# Architecture

One Android app, one cloud service (`cloud/`), one static website. Nobody hosts a server. The service runs on Cloudflare's free plan and is deployed once by the Maintainer; its address is built into the app (`server=` in `brand.properties`).

```
 Phone A                         Service (Cloudflare Worker +            Phone B
 ┌───────────────────────┐       Durable Objects, SQLite)                ┌──────────────────┐
 │ :app   screens, calls,│ HTTPS ┌───────────────────────────┐ HTTPS  │                  │
 │        games, assistant├──────►│ Home: accounts, keys,     ├──────►│  the same app    │
 │        maps, timers    │  WSS  │   mailboxes, game rooms   │  WSS  │                  │
 │ :core  engine, crypto, │◄──────┤ Files: sealed file blobs  │◄──────┤                  │
 │        SQLCipher, Tink │       │ STUN always, TURN optional│       │                  │
 └──────────┬────────────┘       └───────────────────────────┘       └────────┬─────────┘
            │                                                                  │
            └────────────── calls: WebRTC, phone to phone, DTLS-SRTP ─────────┘
```

## The app (`android/`)

| Module | Holds | Knows nothing about |
|---|---|---|
| `:core` | engine, encryption, database, network, vault, backup | screens |
| `:app` | screens, calls, games, assistant, maps, notifications, background work | the network protocol |

- **One writer.** `Engine` runs every change of state on one thread inside a database transaction (`tx { }`). Side effects (network, files) are queued and run only after the transaction is stored. A crash at any point leaves either the old or the new state.
- **Outbox first.** Sending means: encrypt the content for storage, write the message and an outbox row, commit. A send loop encrypts for each receiving device at the last moment, posts, and marks the row done. Nothing is lost when the network or the app goes away.
- **Inbox once.** Each envelope has a random id. The service refuses duplicates per sender, the app remembers what it has handled, and it acknowledges only after the transaction is stored.
- **Screens read the database.** Every screen observes a query (Room flows, paging for long chats). There is no second copy of the state to keep in step.
- **Files** are encrypted while they are written (64 KB segments) and decrypted while they are read, also when a video is being played. The same encrypted bytes lie on the phone and on the server.
- **Scheduled messages are sent by the phone, not by the service.** `Later` (in `core`) holds a message and its attachments until its time. `app/work/Timers.kt` sets an Android alarm (exact if the person allows it, else a few minutes late); when it fires, the engine turns the row into a normal message with an outbox row. If the phone is off, the message goes when the phone is back on, but not if it is more than 12 hours late: it then stays in the list marked late and the person decides. The service never holds a message for later.
- **Background.** While the app is on screen (and during calls, uploads and live location) it holds a WebSocket. After that the service asks Google to wake the phone when something waits (`cloud/src/wake.ts`, `app/work/Delivery.kt`): the signal is empty, the phone opens its own line and fetches. There is no permanent notification. Where Google cannot wake the phone (no Google services, "Without Google" in the settings, a service without `FCM_KEY`), a small foreground service holds the line if the person wants messages at once; otherwise a check runs about every 15 minutes.

### Life of a message

1. Compose → `chats.send` → rows in `Message` and `Outbox`, one transaction. The screen shows it at once.
2. Send loop: for every device of every receiver fetch a key bundle if there is no session, pad the content to a multiple of 160 bytes, encrypt with the Double Ratchet, `POST /v1/messages`.
3. The service hands the envelope over, or stores it if the phone is away or does not confirm within 2.5 s, and pushes what waits over the receiver's WebSocket, at most 50 unacknowledged at a time.
4. The receiver decrypts, stores and acknowledges. The service deletes the envelope.
5. A receipt goes back the same way (if the person allows receipts).

If decryption fails, the receiver drops that session, says "Waiting for this message" and asks the sender to send it again. The sender keeps the plain content of recent messages for this for 3 days, encrypted on the phone, and answers at most twice per message.

### Groups

A group is a list of people that only the phones know. A group message is encrypted for each person separately (at most 100 people). The service sees single envelopes and does not learn that a group exists or what it is called.

### Calls

A call is a set of WebRTC connections between the phones, one for each pair (at most 32 people, 8 with video; 6 and 4 while somebody in it has version 1.1.0 or older). Offers, answers and network routes travel as normal encrypted messages, so the keys of the sound and the pictures never reach the service in readable form. The service always hands out STUN addresses. If two phones cannot reach each other directly, a TURN relay forwards the encrypted packets: ExpressTURN, and for voice calls that still find no way a small reserve at Metered. Both are free accounts of the Maintainer without a card, and the service counts how often it hands them out in a month (`cloud/README.md`). When neither answers, two phones behind strict mobile networks may fail to connect a call. What somebody writes during a call is a normal message of that chat, shown over the call (`calls/CallWords.kt`).

### Games

The service is the referee: its `Home` object rolls the dice, shuffles, checks every move and keeps the game when phones go away. Phones send wishes ("move token 2") and draw what comes back. Games are the one feature the service can read: it sees the moves, not the chat beside them. See [GAMES_PROTOCOL.md](GAMES_PROTOCOL.md).

### Assistant

`Assistant` asks a `Brain`: the phone's own model (Gemini Nano through AICore, in whichever of its four versions Android offers; on Wi-Fi it is fetched by itself once the assistant is on) if there is one, else a model file the person downloaded (LiteRT-LM), else none. `Catalogue` lists the models on Hugging Face that write text, run on any phone, need no account and fit this phone's memory; the size and the SHA-256 of a file come from the site before the download and are checked after it. Without a model it only picks out questions, dates and links. The suggested words above the text field are no part of it and need no model: `Sayings` reads a text (word, spelling, kind), `Habits` finds what was answered to the like of it, `Rounds` what this person writes by themselves at this time, in this order and place. All three count in the stored messages; what those cannot tell stands in `Trace` and `Spot`, which no copy contains. `Offers` keeps the app from offering two things on one day. It reads what a tap hands to it. Nothing runs before the person switches it on.

### Small signs between two people

`Nears` (in `core`) keeps one book for each chat of two in `Kv`: greetings, support, promises, patches, and the half hours of the last fourteen days in which both were there. What concerns the other one travels as `NearSign`, an encrypted message that older apps leave out; the half hours never leave the phone. Each sign carries the time of the one who gave it, always later than the one before, so that signs in the wrong order do no harm. A greeting is an ordinary text message with a mark (`Memory` of the list `greeting`); of two phones of one person only the one on which it was turned on sends it. `Timers` rings for it.

`OnePerson`: whom a status is for that only one person gets stands in `Kv` under `storyFor/` and the name of the status, on both sides; its deletion goes to that person alone. `Faces` keeps the old profile pictures in `Kv` under `then/` and the contact (one's own: `then/me`), as a list of the encrypted files that were shown; who may keep one's own stands under `thenRule` and travels as `OldFaces`. The files are counted, swept and backed up under these books.

### New versions

`Updates` (in `app/work`) reads `update.json`, which every release carries beside its installer: version, number, size, SHA-256, the oldest Android, a few lines of news. The installer is fetched with a resumable download and kept only if size, SHA-256, package name, version and signing certificate are right; Android looks at the certificate again. It is handed over through `PackageInstaller`, from Android 12 on without a question where Android permits it. By itself this happens only while the app is not on screen, nobody speaks and no wake-up is within 45 minutes. What Android has asked once is not asked again by itself.

### Wake-ups

`Wakes` (in `core`) holds the plan and everything that follows from the time given to it: the next ringing, rounds, naps, what came of it. The plan (`WakeState`) and what the sleeper's phone says of it (`WakeMark`) travel as normal encrypted messages; the service knows nothing of either. Only the phone on which the yes was given rings.

`Morning` (in `app/work`) sets the phone's alarm clock (`setAlarmClock`) for the next moment. A foreground service rings for a minute at a time, with the page `MorningActivity` before the locked screen. The next round is stored and set before the first one is over, so that an ended app rings again. The bells are made as they are played (`Bells`), at the loudness of alarms.

After a restart, before the first unlocking, the database cannot be read. For that case one number, the next moment, lies in storage that Android can read by then. `MorningReceiver` sets the alarm again from it and the service rings plainly. `App.begin` opens nothing before the unlocking.

The phone speaks through `Mouth` (`PhoneMouth`: Android's own voices, only those that need no network). `MorningVoice` goes on when the page has closed and is hushed when it rings again. The page listens only after it has finished speaking, and the time for the answer begins after the words.

Spoken answers: `TinyEars` is the engine tinyASR behind a small door in C (`android/hear`), a language pack is fetched once after a yes and judged by its SHA-256 (`Tongues`). `WakeWords` turns the words into awake, not today, or so many minutes; what is not certain is asked again.

Voice messages as text and speaking to the assistant go through `Scribe` (`PhoneScribe`: the same engine and the same packs as captions and spoken answers). A voice message is unpacked in memory and given to the engine bit by bit; nothing readable is put on the storage, and of the sound at most twenty seconds are held. For mixed speech, `Pieces` cuts in the pauses and a small judge says which language each piece is. `Assistant.way` decides who writes: the pack if it is there, then Android's recogniser, then a model that hears. `Spoken` turns what was heard as Tanglish into Latin letters, with the spelling of the person's own chats. Spoken words only fill the field: nothing is asked before a touch, and `Recall` answers questions about chats without a model.

### Maps

Position pins and live location are drawn on OpenStreetMap pictures; the search for places uses OpenStreetMap's search (`ui/Map.kt`). It is the setting "Maps", on by default. When on, OpenStreetMap sees the map area and the phone's internet address. When off, a position can still be sent as numbers. No map data goes through the service.

## The service (`cloud/`)

TypeScript on Cloudflare Workers and Durable Objects with SQLite storage, free plan only. Details, costs per action and capacity: [cloud/README.md](../cloud/README.md).

| Part | Job |
|---|---|
| `Worker` (`src/worker.ts`) | Stateless router. Answers `/healthz`, strips `x-relay-*` headers, checks the admin token, sends everything else to `Home`; file requests go through `Home.gateBlob` and then to a `Files` object. |
| `Home` (`src/home.ts`, `store.ts`, `rooms.ts`, `games/`) | One object: accounts, devices, keys, invitations, handles, mailboxes, pairing boxes, game rooms, TURN counter. WebSocket Hibernation API; one alarm for computer moves, game timeouts and housekeeping. |
| `Files` (`src/files.ts`) | Attachments in rows of at most 1 MiB, in 16 objects chosen by the file id. |

- **Open sign-up with proof of work.** No invitation is needed: the phone asks for a challenge, finds a 16-bit proof of work (65,000 hashes on average), and registers. Limits: 20 accounts per internet address per day, ceiling 2,000 accounts.
- **Free-plan limits stop the service instead of billing.** Each account may store 6,000 messages a day (`SENDER_PER_DAY`), the message database stops growing at 400,000,000 bytes (`MAIL_QUOTA_BYTES`), files stop at 4,500,000,000 bytes in all and a quarter of that for one account. All answer `507 quota_exceeded`. Cloudflare's own daily limits end at 00:00 UTC.
- **Messages pass through.** A message for a connected phone is handed over on its connection and not stored; only without a confirmation within 2.5 s, or for a phone that is away, it is. Sending uses the same connection.
- **Files leave when everybody has them.** Each phone reports a file once it has it (`Held` keeps the report until the service confirms). For old files the phones ask each other (`core/Finder.kt`).
- **Transport** is ordinary HTTPS and WSS with public certificates. The app pins no key by default (a test build can: `-PserverPin`).
- **Deployment** is the workflow `.github/workflows/service.yml`: tests, deploy, check `/v1/server`.
- The app's tests run the real Android client against the real service through `cloud/dev-server.mjs` (Miniflare/workerd on the build computer).

## The website (`site/`)

Static files, no build tool, no third-party request. `scripts/site.py` fills in the product name.

The first page is a film that follows the scrolling: `film.css` lays every act out so that the page is whole without a script and for people who ask for less movement; `film.js` (own code, no library) then pins the acts, draws the thread on two canvases and the cloth with one WebGL shader. A phone that cannot keep up gets a coarser cloth, then a still one. The privacy page and the page for a wrong address use `style.css`.

## Names

The product name, the application id, the link scheme, the version and the service address are in one file, `brand.properties`. Code uses neutral names (`relay`, `app.relay`), so the product can be renamed without touching it.
