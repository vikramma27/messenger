# Architecture

One Android app, one server program, one static website. No other service is needed.

```
 Phone A                         Relay (one Go program)                 Phone B
 ┌───────────────────────┐       ┌───────────────────────────┐       ┌──────────────────┐
 │ :app   screens, calls,│ HTTPS │ accounts, public keys      │ HTTPS │                  │
 │        games, assistant├──────►│ mailbox of sealed envelopes├──────►│  the same app    │
 │ :core  engine, crypto,│  WSS  │ sealed file blobs          │  WSS  │                  │
 │        SQLCipher, Tink │◄──────┤ game referee               │◄──────┤                  │
 └──────────┬────────────┘       │ TURN/STUN for calls        │       └────────┬─────────┘
            │                    └───────────────────────────┘                │
            └────────────── calls: WebRTC, phone to phone, DTLS-SRTP ─────────┘
```

## The app (`android/`)

| Module | Holds | Knows nothing about |
|---|---|---|
| `:core` | engine, encryption, database, network, vault, backup | screens |
| `:app` | screens, calls, games, assistant, notifications, background work | the network protocol |

- **One writer.** `Engine` runs every change of state on one thread inside a database transaction (`tx { }`). Side effects (network, files) are queued and run only after the transaction is stored. A crash at any point leaves either the old or the new state.
- **Outbox first.** Sending means: encrypt the content for storage, write the message and an outbox row, commit. A send loop encrypts for each receiving device at the last moment, posts, and marks the row done. Nothing is lost when the network or the app goes away.
- **Inbox once.** Each envelope has a random id. The server refuses duplicates per sender, the app remembers what it has handled, and it acknowledges only after the transaction is stored.
- **Screens read the database.** Every screen observes a query (Room flows, paging for long chats). There is no second copy of the state to keep in step.
- **Files** are encrypted while they are written (64 KB segments) and decrypted while they are read, also when a video is being played. The same encrypted bytes lie on the phone and on the server.
- **Background.** While the app is on screen it holds a WebSocket. In the background a small foreground service holds it if the person wants messages at once; otherwise a check runs about every 15 minutes. No push service of Google or anybody else takes part.

### Life of a message

1. Compose → `chats.send` → rows in `Message` and `Outbox`, one transaction. The screen shows it at once.
2. Send loop: for every device of every receiver fetch a key bundle if there is no session, pad the content to a multiple of 160 bytes, encrypt with the Double Ratchet, `POST /v1/messages`.
3. The relay stores the envelope and pushes it over the receiver's WebSocket, at most 50 unacknowledged at a time.
4. The receiver decrypts, stores and acknowledges. The relay deletes the envelope.
5. A receipt goes back the same way (if the person allows receipts).

If decryption fails, the receiver drops that session, says "Waiting for this message" and asks the sender to send it again. The sender keeps the plain content of recent messages for this for 3 days, encrypted on the phone, and answers at most twice per message.

### Groups

A group is a list of people that only the phones know. A group message is encrypted for each person separately (at most 50 people). The relay sees single envelopes and does not learn that a group exists or what it is called.

### Calls

A call is a set of WebRTC connections between the phones, one for each pair (at most 6 people, 4 with video). Offers, answers and network routes travel as normal encrypted messages, so the keys of the sound and the pictures never reach the relay in readable form. If two phones cannot reach each other directly, the relay forwards the encrypted packets (TURN).

### Games

The relay is the referee: it rolls the dice, shuffles, checks every move and keeps the game when phones go away. Phones send wishes ("move token 2") and draw what comes back. Games are the one feature the relay can read: it sees the moves, not the chat beside them. See [GAMES_PROTOCOL.md](GAMES_PROTOCOL.md).

### Assistant

`Assistant` asks a `Brain`: the phone's own model (AICore) if there is one, else a model file the person downloaded (LiteRT-LM), else none. Without a model it only picks out questions, dates and links, and offers ready-made replies. It reads what a tap hands to it. Nothing runs before the person switches it on.

## The server (`server/`)

One Go program without external parts: HTTPS and WebSocket, SQLite, TURN/STUN, games, nightly backup, certificate handling. `internal/api` (protocol), `internal/store` (database), `internal/games` (rules), `internal/netx` (addresses, invitations as QR code). First start creates the database, a configuration file, a TLS key and an administrator invitation.

## The website (`site/`)

Static files, no build tool, no third-party request. `scripts/site.py` fills in the product name.

## Names

The product name, the application id and the link scheme are in one file, `brand.properties`. Code uses neutral names (`relay`, `app.relay`), so the product can be renamed without touching it.
