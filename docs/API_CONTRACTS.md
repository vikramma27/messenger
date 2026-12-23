# API contracts

Protocol version 1. JSON over HTTPS; bytes as standard base64. Sign-in: `Authorization: Bearer <token>`. The number is the limit of calls per minute, for each account (or internet address before sign-in).

**Errors** always look like `{"error":"code","detail":…}` with a fitting HTTP status. Codes: `unauthorized auth_failed device_removed rate_limited not_found invite_invalid handle_taken handle_invalid too_many_devices quota_exceeded too_large device_mismatch wrong_offset upload_busy room_full game_started need_players host_only too_many_rooms not_your_turn illegal_action bad_action game_over not_playing already_used` and `bad` codes that name the wrong field.

## Without signing in

| Call | Per min. | Body → answer |
|---|---|---|
| `GET /healthz` | – | → `{"status":"ok"}` |
| `GET /` | 60 | → page for people who open an invitation in a browser. The invitation is behind `#`, so it is not sent to the server |
| `GET /v1/server` | 60 | → `{name, version, protocol, openSignup, maxBlob, blobDays, turn}` |
| `POST /v1/accounts` | 10 | `{handle, identityKey, recoveryKey, invite, device}` → session |
| `POST /v1/auth/challenge` | 60 | → `{nonce}`, valid once |
| `POST /v1/auth/token` | 60 | `{accountId, deviceId, nonce, signature}` → session |
| `POST /v1/auth/recover` | 10 | `{accountId, nonce, signature, replace, device}` → session. `replace` removes all other devices |
| `PUT /v1/pair/{id}/{new\|old}` | 20 | encrypted bytes, at most 64 KB; the first write counts |
| `GET /v1/pair/{id}/{new\|old}` | 60 | waits up to 25 s → bytes, `204` nothing yet, `404` over |

`session` = `{accountId, deviceId, handle, token, expiresAt, serverTime}`. `device` = `{name, authKey, registrationId, signedPreKey, kyberPreKey, preKeys[], kyberPreKeys[]}`, a prekey is `{id, key, sig?}`. Handles match `^[a-z][a-z0-9_]{2,23}$`.

**Signatures.** The text `relay-auth-v1|<purpose>|<nonce>|<account>|<device>` with ECDSA P-256/SHA-256 (DER). Purpose `token`: the device's key. Purpose `recover`: the key made from the recovery key, device 0.

## Account, devices, keys

| Call | Per min. | Body → answer |
|---|---|---|
| `GET /v1/accounts/me` | 60 | → account |
| `PATCH /v1/accounts/me` | 20 | `{handle, discoverable}` |
| `DELETE /v1/accounts/me` | 5 | everything of the account is removed |
| `GET /v1/devices` | 60 | → `{devices:[{id,name,created,seenDay}], current}` |
| `DELETE /v1/devices/{id}` | 20 | |
| `POST /v1/pair` | 10 | → `{id, seconds}` for linking a phone |
| `GET /v1/handles/{handle}` | 20 | → `{accountId, …}` if that person allows being found, else `not_found` |
| `POST /v1/invites` | 10 | → an invitation for one person |
| `GET /v1/keys` | 60 | → how many one-time keys are left |
| `PUT /v1/keys` | 30 | `{signedPreKey, kyberPreKey, preKeys, kyberPreKeys}` |
| `GET /v1/keys/{account}` | 120 | → identity key and one bundle per device. At most 20 a minute for the same person, so nobody can use up the one-time keys |
| `GET /v1/turn` | 60 | → `{urls, username, credential, …}` for calls, short-lived |

## Messages

`POST /v1/messages` (1200) `{envelopes:[…]}`, at most 500, answers `{ts}`.

```json
{"guid":"random, 8–64 characters","to":"account","device":1,"registrationId":123,"kind":"pre | msg","body":"base64, at most 256 KB","ephemeral":false,"ttl":0}
```

All or nothing. If the devices of a receiver changed: `409 device_mismatch` with the missing, extra and stale ones; the phone fetches keys and tries again. The same `guid` from the same device is stored once. `ephemeral` (typing, call signals) goes only to phones that are connected now. Waiting messages are kept 30 days, at most 10 000 for each device.

`GET /v1/ws` (WebSocket). From the server: `{"t":"msgs","msgs":[{id?,guid,from,fromDevice,kind,body,ts}]}`, `{"t":"idle"}` when nothing waits, `{"t":"room","room":…}`. From the phone: `{"t":"ack","ids":[…]}`. At most 50 unacknowledged; the rest follows. `body` is readable only by the receiving phone; what is inside is described in `core/Content.kt`.

## Files

| Call | Per min. | |
|---|---|---|
| `POST /v1/blobs` | 240 | `{size}` → `{id}` |
| `HEAD /v1/blobs/{id}` | 600 | header `Upload-Offset`: how much has arrived (own files) |
| `PATCH /v1/blobs/{id}` | 1200 | bytes from `Upload-Offset` on; goes on after a break |
| `GET /v1/blobs/{id}` | 1200 | bytes, ranges allowed |
| `DELETE /v1/blobs/{id}` | 240 | own files |

The id is a random secret of 128 bits. It travels with the key inside the encrypted message.

## Games

`GET /v1/rooms`, `POST /v1/rooms {kind}`, `GET /v1/rooms/{id}`, `POST /v1/rooms/{id}/{op}` with `join leave addBot removeBot start action rematch`. Kinds `ludo`, `vannam`, `santhai`. A room is `{id, kind, secret, host, status, rev, seats[], you, minSeats, maxSeats, timeLeft, game, events[]}`; `game` holds only what this player may see. Moves: [GAMES_PROTOCOL.md](GAMES_PROTOCOL.md).

## Links

`<scheme>://join?h=host&p=pin&n=name&c=code` invites to a server; with `u` (account), `w` (name), `k` (key) and `s` (one-time secret) it also connects with a person. `<scheme>://link?h=…&p=…&b=box&k=key` links a phone. The web form is `https://host/#…`. `p` is the SHA-256 of the server's public key, base64url.

## Compatibility

New fields may appear at any time; unknown ones are ignored. A change that old apps cannot live with raises `protocol`; an app that is too old then says so when somebody joins.
