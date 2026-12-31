# API contracts

Protocol version 1, served by the service in `cloud/` (see also [cloud/README.md](../cloud/README.md)). JSON over HTTPS; bytes as standard base64. Sign-in: `Authorization: Bearer <token>`. The number is the limit of calls per minute, for each account (or internet address before sign-in).

**Errors** always look like `{"error":"code","detail":…}` with a fitting HTTP status. Codes: `unauthorized auth_failed device_removed rate_limited signup_today not_found method_not_allowed invite_invalid handle_taken already_yours handle_invalid too_many_devices quota_exceeded too_large device_mismatch wrong_offset upload_busy upload_interrupted pow_required pow_invalid signup_full internal room_full game_started need_players host_only too_many_rooms not_your_turn illegal_action bad_action unknown_word game_over not_playing already_used already_tried word_closed not_yet not_done too_soon is_here wrong_code wake_off wake_refused incomplete too_many_keys backup_key` and `bad` codes that name the wrong field. `game_unknown` (room kind not known) also exists. `quota_exceeded` is `507` and covers five limits: the daily file allowance per account, the file store (all together, and a quarter of it for one account), 6,000 stored messages per account and UTC day (each 8 KB of a message count as one, and so does whatever else an account has written, such as changes of a table; giving something back is always possible), a full message database (400,000,000 bytes), and 10,000 messages that wait for one phone. The last stops only what goes to that phone alone: others in the same request are served.

## Without signing in

| Call | Per min. | Body → answer |
|---|---|---|
| `GET /healthz` | – | → `{"status":"ok"}` |
| `GET /` | 60 | → page for people who open an invitation in a browser. The invitation is behind `#`, so it is not sent to the service. With `DOWNLOAD` set the page leads somebody without the app through getting it |
| `GET /.well-known/assetlinks.json` | 60 | → which app, signed with which certificate, may open the service's links (Android asks for it when the app is installed, and then opens invitations in the app without the browser). `404` when `APP_ID` or `APP_CERT` is not set |
| `GET /numbers` | 60 | → the page of the owner's numbers. It holds no number; the key is behind `#`, so it is not sent with the page |
| `GET /v1/numbers` | 30 | Needs `Authorization: Bearer <key>`, where the key is HMAC-SHA-256 of the word `numbers` under `ADMIN_TOKEN`, base64url (no sign-in and not the operator's token) → `{at, today, now, left, days, words}` (`words`: how many hidden words of Hushword are open, wait, and were opened). `now` and each of `days` hold `accounts, fresh, today, week, month, phones` (`fresh`: made on that day; `today, week, month`: accounts with a phone in touch on that day and in the 7 and 30 days that end with it); `days` also `date`. Only days that are over stand in `days`, two years of them. A day is India's (UTC+5:30). `left`: accounts of our own tests, counted nowhere else. After 10 wrong keys a minute `429`; `404` without an `ADMIN_TOKEN` of 24 characters or more |
| `GET /v1/server` | 60 | → `{name, version, protocol, openSignup, maxBlob, blobDays, turn, powDifficulty}`. `openSignup` is false when sign-up is off or the ceiling (2,000 accounts) is reached. `turn` is true only when a relay is set up and its month is not used up; without one `/v1/turn` returns STUN only |
| `GET /v1/accounts/challenge` | 60 | → `{nonce, difficulty, expires}`; the nonce is tied to the caller's address, valid 10 minutes, once |
| `POST /v1/accounts` | 10 | `{handle, identityKey, recoveryKey, invite, device, pow}` → session. `invite` may be empty while sign-up is open. `pow` = `{nonce, solution}`: SHA-256 of `relay-signup-v1\|<nonce>\|<handle>\|<solution>` starts with `difficulty` zero bits; `solution` is 1 to 32 characters of `A-Za-z0-9_-`. Errors `pow_required`, `pow_invalid`, `signup_full` (all 403), `signup_today` (429) after 20 sign-ups from one address in a UTC day. `409 already_yours` with the account id as `detail`: the same request (handle, identity, recovery and device key) has opened an account before and its answer was lost; the phone then signs in with `POST /v1/auth/token`. This is looked at before invitation and riddle |
| `GET /v1/accounts/{id}/known` | 60 | → `{known}`: whether this account still exists; a phone that was signed out asks before it opens a new account with its chats |
| `POST /v1/auth/challenge` | 60 | → `{nonce}`, valid once |
| `POST /v1/auth/token` | 60 | `{accountId, deviceId, nonce, signature}` → session |
| `POST /v1/auth/recover` | 10 | `{accountId, nonce, signature, replace, device}` → session. `replace` removes all other devices |
| `POST /v1/halves/{id}/open` | 10 | `{proof}` → `{half}`; `403 wrong_code` with `{left}`: ten wrong ones and it is gone for good; `404` gone. Without signing in: who comes back with a new phone has no account yet |
| `PUT /v1/pair/{id}/{new\|old}` | 20 | encrypted bytes, at most 64 KB; the first write counts |
| `GET /v1/pair/{id}/{new\|old}` | 60 | waits up to 25 s → bytes, `204` nothing yet, `404` over |

`session` = `{accountId, deviceId, handle, token, expiresAt, serverTime}`. `device` = `{name, authKey, registrationId, signedPreKey, kyberPreKey, preKeys[], kyberPreKeys[]}`, a prekey is `{id, key, sig?}`. Handles match `^[a-z][a-z0-9_]{2,23}$`.

**Signatures.** The text `relay-auth-v1|<purpose>|<nonce>|<account>|<device>` with ECDSA P-256/SHA-256 (DER). Purpose `token`: the device's key. Purpose `recover`: the key made from the recovery key, device 0.

## Account, devices, keys

| Call | Per min. | Body → answer |
|---|---|---|
| `GET /v1/accounts/me` | 60 | → account |
| `PATCH /v1/accounts/me` | 20 | `{handle, discoverable}` |
| `DELETE /v1/accounts/me` | 5 | everything of the account is removed; only a goodbye sent in the last ten minutes with a life of exactly a week still waits for phones that are off |
| `GET /v1/devices` | 60 | → `{devices:[{id,name,created,seenDay}], current}` |
| `DELETE /v1/devices/{id}` | 20 | |
| `POST /v1/pair` | 10 | → `{id, seconds}` for linking a phone |
| `POST /v1/pair/{id}/keep` | 30 | the old phone still makes the copy: a box in which a new phone waits stays open for its whole time again; `404` over |
| `PUT /v1/phone` | 5 | `{number}` (E.164, or `""`): be found by it. Only a keyed hash is kept |
| `GET /v1/phone` | 30 | → `{set}` |
| `POST /v1/phone/find` | 10, and 50 a day | `{number}` → `{people:[{accountId, handle, identityKey}]}`: who allowed it. Not proven by anybody |
| `GET /v1/handles/{handle}` | 20 | → `{accountId, …}` if that person allows being found, else `not_found` |
| `POST /v1/halves` | 10 | `{proof, half}` (32 bytes each) → `{id}`: one half of the lock of the copy in the person's own cloud |
| `GET /v1/halves/{id}` | 30 | → `{left}`: how many wrong codes it still bears (own ones), `404` gone |
| `DELETE /v1/halves?but={id}` | 10 | removes the person's halves, all but this one |
| `POST /v1/invites` | 10 | → `{code, days}`: a code for one person, valid 7 days. The app's friend invitations do not need it |
| `GET /v1/keys` | 60 | → how many one-time keys are left |
| `PUT /v1/keys` | 30 | `{signedPreKey, kyberPreKey, preKeys, kyberPreKeys}` |
| `GET /v1/keys/{account}` | 120 | → identity key and one bundle per device. At most 20 a minute for the same person, so nobody can use up the one-time keys |
| `GET /v1/turn` | 60 | → `{urls, username, credential, ttl}` for calls. STUN addresses always; ExpressTURN when its secrets are set (at most 5,000 grants a month for the whole service), else Cloudflare's relay if that is set up (at most 300). `?reserve=1`: Metered, for voice only (at most 100 a month). Empty `username` means STUN only |
| `POST /v1/older` | 30 | `{accounts}` (up to 200) → `{older}`: those with a phone whose app cannot take a group of more than fifty people. A phone that was not in touch for thirty days does not count |

## Messages

`POST /v1/messages` (1200) `{envelopes:[…], blobs:[…]}`, at most 500 envelopes, answers `{ts}`. `blobs` names the files this message brings (at most 100, own ones): the service lists the phones addressed, and forgets a file when each of them has said `got`.

An envelope may carry `wake`: 0 this never wakes a phone, 1 it does (default), 2 it does and is urgent (a call).

`PUT /v1/wake` (20) `{address}` says where Google can wake this phone; it is tried with Google first, without waking anybody. Answers `409 wake_off` when the service has no `FCM_KEY`, `503 wake_refused` when Google refuses the key, `400` for an address Google does not know. `DELETE /v1/wake` (20) forgets it. When a phone connects it is told `{"t":"wake","known":true or false}`.

Over the live line: `{t:"seen", on, to}` says that the app came on the screen of this phone or left it, and which contacts may know (at most 1000; none: nothing is kept). Coming is answered with `{t:"last", of: {account: time}}`: when those of them were last here who name this person too. Whoever has the app open is left out. Fetching or confirming messages changes nothing of it. A line that breaks while the app is open counts as leaving.

`{t:"busy", for: seconds}` (0 to 7200, 30 times a minute) says that the person of this phone is in another call, until then unless it is said again; 0: not (any more), but would say so; -1: does not let it be known. Those of the contacts named in `seen` who have the app open get `{t:"busy", of: {account: ms left}}` at once, and whoever opens it later gets it after `last`. Nothing says which call it is or with whom. For somebody who names nobody, nobody hears of it. `{t:"ask", who}` (30 a minute) asks for one person: the answer is `busy` when it is known, and a phone of theirs that says such things and has no line open is asked through Google with normal priority, at most every two minutes, or every 50 seconds during a call.

```json
{"guid":"random, 8–64 characters","to":"account","device":1,"registrationId":123,"kind":"pre | msg","body":"base64, at most 256 KB","ephemeral":false,"ttl":0}
```

All or nothing. If the devices of a receiver changed: `409 device_mismatch` with the missing, extra and stale ones; the phone fetches keys and tries again. The same `guid` from the same device is stored once. `ephemeral` (typing, call signals) goes only to phones that are connected now. Waiting messages are kept 30 days, at most 10 000 for each device.

`GET /v1/ws` (WebSocket). `?can=1` says that this app takes news of groups of more than fifty people; an app that says nothing counts as one that does not. From the service: `{"t":"msgs","msgs":[{id?,guid,from,fromDevice,kind,body,ts}]}`, `{"t":"idle"}` when nothing waits, `{"t":"room","room":…}`. From the phone: `{"t":"ack","ids":[…]}`. At most 50 unacknowledged; the rest follows. Frames are at most 64 KB, `send` 512 KB; a larger one closes the connection (1009).

Two more run over the same connection and save a request each (besides them, `{t:"clock", n}` is answered with the same, `{t:"at", room}` says which table is open on this phone, and `{t:"tell", room, what, value}` passes a fleeting signal to the others at it, at most four a second):

| From the phone | Answer | |
|---|---|---|
| `{"t":"send","n":1,"envelopes":[…],"blobs":[…]}` | `{"t":"sent","n":1,"ts":…}` or `{"t":"no","n":1,"status":409,"error":"…","detail":…}` | the same as `POST /v1/messages`, with the same refusals; without an answer the phone asks again by POST |
| `{"t":"got","ids":[…],"drop":[…]}` | `{"t":"got","ids":[…]}` | `ids`: this phone needs these files no longer; a phone that was not told about a file changes nothing. `drop`: the owner takes them back at once. At most 100 each |

A message for a connected phone is handed over without being stored; it is stored only when the phone does not confirm it within 2.5 s. The sender gets its answer after one of the two, so nothing is lost in between.

 `body` is readable only by the receiving phone; what is inside is described in `core/Content.kt`.

## Files

| Call | Per min. | |
|---|---|---|
| `POST /v1/blobs` | 240 | `{size, to, device}` → `{id}`. `to` and `device` (optional): the one phone it is for, when no message names it; without them and without a message the file stays until it expires |
| `HEAD /v1/blobs/{id}` | 600 | header `Upload-Offset`: how much has arrived (own files) |
| `PATCH /v1/blobs/{id}` | 1200 | bytes from `Upload-Offset` on; goes on after a break |
| `GET /v1/blobs/{id}` | 1200 | bytes, ranges allowed |
| `DELETE /v1/blobs/{id}` | 240 | own files |

The id is a random secret. It travels with the key inside the encrypted message.

**Old files.** The service does not keep them, so phones ask each other, inside encrypted messages (`Want`, `Have` in `core/Content.kt`): who of this chat still has the file with this checksum? One of those that have it is asked to send the same encrypted bytes again, as a new blob for that one phone.

## Games

`GET /v1/rooms`, `POST /v1/rooms {kind, clock, four, alone, turns, letters}`, `GET /v1/rooms/{id}`, `POST /v1/rooms/{id}/{op}` with `join leave addBot removeBot set start action rematch again nudge playFor back call`. `set {twist}` chooses, before the start, between a game's twist and its plain rules; `set {clock}` the seconds for a turn: 0 (no timer), 10, 15, 30 or 60 (older apps say `quick`: a minute or none); `set {four}` between four words and one; `set {letters}` between four words of mixed lengths (0) and of five letters (5). Kinds `words`, `beads`, `ludo`, `vannam`, `carrom`, `pairs`, `boxes`. A room is `{id, kind, secret, host, status, rev, seats[], you, minSeats, maxSeats, twist, quick, until, timeLeft, game, events[]}`; `game` holds only what this player may see. For the person asking there are also `turnAt` (since when it is their turn), `nudgeAt` and `calledAt` (when somebody last nudged them, and when they were called to the table within the last hour), so that a phone tells each of these once, also after a restart; `left: true` goes to the person's other phones when the table was left on one of them. Moves: [GAMES_PROTOCOL.md](GAMES_PROTOCOL.md).

`GET /v1/duels` → `{duels:[{with,kind,won,lost,drawn,past}]}`: head-to-head scores of the account, see [GAMES_PROTOCOL](GAMES_PROTOCOL.md).

## Links

`<scheme>://join?h=host&p=pin&n=name&c=code` names the service (`p` is empty for the deployed service, which has a public certificate); with `u` (account), `w` (name), `k` (key) and `s` (one-time secret) it also connects with a person. `<scheme>://link?h=…&p=…&b=box&k=key` links a phone. The web form is `https://host/#…`. `p`, when present, is the SHA-256 of the service's public key, base64url (only test builds and the local development service use it). The app refuses a link whose host is not its built-in address.

## Compatibility

New fields may appear at any time; unknown ones are ignored. A change that old apps cannot live with raises `protocol`; an app that is too old then says so when somebody joins.

## Admin

Only when the secret `ADMIN_TOKEN` exists (else `404`); `Authorization: Bearer <token>`: `POST /admin/invite {uses,days,admin}`, `GET /admin/accounts`, `DELETE /admin/accounts/{id|handle}`, `GET /admin/stats`, `GET /admin/files`, `GET /admin/meter`, `POST /admin/meter/reset`, `GET /admin/integrations` (each optional part tried for real: `ok`, `off`, `weak` or `bad` with the reason; the last refusal of the relay; `schema: {stored, code}`), `GET /admin/backup` (a backup locked to `BACKUP_KEY`; `409 backup_key` without it), `POST /admin/restore` (the opened backup; only into a service without accounts, else `409 restore`). An invitation made with `admin` skips proof of work and the sign-up limits.
