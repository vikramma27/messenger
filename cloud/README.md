# Cloud relay: Cloudflare Workers + Durable Objects

The only service the app talks to. Nobody runs a server of their own: the Maintainer deploys this once (see
[the deployment guide](../docs/DEPLOYMENT_GUIDE.md)) and the address is built into the app. The HTTP and WebSocket
contract is in [API_CONTRACTS](../docs/API_CONTRACTS.md). Free plan only: SQLite-backed Durable Objects, no R2,
no paid feature, no card. On the free plan the limits stop the service until 00:00 UTC; nothing is charged.

## Architecture

| Part | Job |
|---|---|
| `Worker` (`src/worker.ts`) | Stateless router (10 ms CPU limit). Answers `/healthz`, strips `x-relay-*` headers, checks the admin token (constant time), sends everything else to `Home`. File requests go through `Home.gateBlob` (token, rate limit, owner) and then to a `Files` object. |
| `Home` (`src/home.ts`, `store.ts`, `rooms.ts`, `games/`) | One object (location hint `apac`): accounts, devices, keys, invites, handles, mailboxes, pairing boxes, game rooms, TURN counter. Synchronous SQL. |
| `Files` (`src/files.ts`) | Attachments in rows of at most 1 MiB. 16 objects, chosen by the file id, so none nears 1 GB. |

- WebSocket Hibernation API only (`ctx.acceptWebSocket`, `webSocketMessage`, `setWebSocketAutoResponse` for a text `ping`). Per-socket state (account, device, position, frames in flight) lives in the socket attachment. No timers keep an object awake; computer moves, game timeouts and housekeeping use one alarm.
- Few writes: tables are `WITHOUT ROWID`, there are only three secondary indexes (the unique handle, the owner of a file, the account of a half key); who was in touch is written once a day for each phone; tokens hold the account id so no token index exists; one-time keys are one list row per device and kind.
- Rate limits are in object memory (per minute). Lost when the object is evicted; accepted. The sign-up count per address, used login nonces and the TURN counter are stored.
- Three limits protect the free allowance. All answer `507 quota_exceeded`, and the app shows "The free service has reached its limit for now":

| Limit | Default | What it stops |
|---|---|---|
| `SENDER_PER_DAY` | 6,000 | Stored messages one account may send in a UTC day. Counted one per receiving device and for each 8 KB; whatever else an account has written (a move, new keys, a file) counts as one, too; a message handed straight to a connected phone counts a tenth, so 60,000 of those; typing and call signals (`ephemeral`) are not counted. One account cannot use up the daily allowance of everybody. The count is kept in memory and written to storage every 25 messages, so an evicted object may forget up to 24. |
| `MAIL_QUOTA_BYTES` | 400,000,000 | New stored messages once the `Home` database is larger than this. Messages already stored are still delivered. |
| `BLOB_QUOTA_BYTES` | 4,500,000,000 | New uploads once all files together reach this. One account may hold at most a quarter of it (1,125,000,000 bytes) at a time, and 20 times the largest file (2 GB) per UTC day. |

With `NO_LIMITS` (tests only) the per-day message count is off; the database size limit stays.

## Cost of everyday actions (measured)

Measured in workerd with the real code (`test/meter.test.ts`; rows are SQL cursor counts, plus 1 row written for every alarm set). "Worker requests" are HTTP requests from the phone; "DO requests" are Durable Object invocations (fetch, RPC, alarm, socket close); "WS in" are incoming WebSocket messages, billed 20:1.

| Action | Worker requests | DO requests | WS in | Rows read | Rows written |
|---|---|---|---|---|---|
| Sign-up (challenge + register) | 2 | 2 | 0 | 1 | 7 |
| One-to-one message **with its two receipts**, both phones connected | 0 | 0 | 6 | 6 | **0** |
| One-to-one message to a phone that is away, and its delivery when it connects | 1 | 2 | 1 | 11 | 2 |
| Group message to 10, all connected | 0 | 0 | 11 | 19 | **0** |
| 5 MB photo with its message: sent, fetched, forgotten by the service | 3 | 7 | 3 | 53 | 21 |
| 100 MB video, the same way | 15 | 31 | 3 | 294 | 223 |
| One game move (two players online) | 1 | 1 | 0 | 1 | 1 |
| The first contact of a phone on a new day (India's), on top of what it does | 0 | 0 | 0 | 0 | 1 |
| A new day begins: the sums of the ended one are kept (every account and phone is read once) | 0 | 1 | 0 | 2 for each phone | 3 |
| Connecting and disconnecting, however long in between | 0 | 2 | 0 | 2 | 2 |

Pings cost nothing: Cloudflare charges neither for outgoing WebSocket messages nor for incoming protocol pings, which are what the app sends (Durable Objects pricing page, read on 24 December 2026).

### Capacity on the free plan

Daily limits: 100,000 requests (WebSocket messages 20:1), 100,000 rows written, 5,000,000 rows read. Everything below is worked out from the table; it was not tried with real traffic.

| If the whole day were only this | A day | Bound by |
|---|---|---|
| One-to-one messages with receipts between connected phones | about 330,000 | requests |
| Messages to phones that are away | about 50,000 | rows written |
| Half and half | about 100,000 | rows written |
| Group messages to 10 connected people, without receipts | about 180,000 | requests |
| Photos of 5 MB | about 4,700 | rows written |
| Videos of 100 MB | about 440 | rows written |
| Game moves | about 100,000 | rows written |

- These share one allowance: a day of 2,000 photos leaves a little over half of it for messages.
- Nothing fills up over the years. Messages leave when they are delivered, files when everybody has them; what stays for good is a few small rows for each account.
- 2,000 accounts (the ceiling) that connect ten times a day use 40,000 requests and 40,000 rows written, and one row more for each phone, once a day. That leaves about 100 messages between connected phones, or 30 to phones that are away, for each account and day.
- `Home` may be awake all day: 86,400 s with 128 MB are 11,059 GB-s of the 13,000 a day.
- Only files that somebody has not fetched take up space: 4.5 GB, about 900 photos of 5 MB, for up to 30 days.

## Sign-up protection

`GET /v1/server` returns `openSignup` (true while the config flag is on and the account ceiling is not reached) and `powDifficulty`. `POST /v1/accounts` needs no invitation when `openSignup` is true; an invitation still links two people. Order of checks: body, invitation (if given or required), then for non-owner invitations: proof of work, account ceiling, address limit.

Proof of work:

1. `GET /v1/accounts/challenge` returns `{"nonce":"<base64url>","difficulty":N,"expires":<ms since epoch>}`. The nonce is 32 bytes (time, difficulty, random, 16-byte HMAC), bound to the caller's address (IPv6 as /64), valid 10 minutes, usable once.
2. Find a `solution`: a string of 1 to 32 characters from `A-Za-z0-9_-`.
3. `SHA-256` of the UTF-8 text `relay-signup-v1|<nonce>|<handle>|<solution>` must start with at least `difficulty` zero bits (counted from the most significant bit of the first byte).
4. Send it in the register body as `"pow":{"nonce":"...","solution":"..."}`.

Errors: `403 pow_required` (missing, bad or foreign nonce, too easy), `403 pow_invalid` (wrong solution or nonce already used), `403 signup_full` (account ceiling), `429 signup_today` (address limit per day, kept in storage). With difficulty 0 the challenge still works and no work is needed. Default difficulty 16 bits, about 65,000 hashes on average: roughly a third of a second in plain Node here (about 185,000 a second); not measured on a phone. An invitation created with `admin` skips the work and the limits.

## Configuration

Variables in `wrangler.jsonc` (strings). Secrets are set with `wrangler secret put`.

| Name | Default | Meaning |
|---|---|---|
| `NAME`, `VERSION`, `SCHEME` | Private relay, dev, relayapp | Shown on the page and in invitations |
| `DOWNLOAD` | empty | Address of the app's file; the page of an invitation then has a button to get the app |
| `APP_ID`, `APP_CERT` | empty | The app and the SHA-256 of its certificate for `/.well-known/assetlinks.json`: Android opens invitations in the app |
| `PUBLIC_HOST` | empty | Host in admin invitation links |
| `OPEN_SIGNUP` | true | Allow sign-up without invitation |
| `ACCOUNT_CEILING` | 2,000 | Accounts at which open sign-up stops |
| `POW_DIFFICULTY` | 16 | Leading zero bits; 0 turns the work off |
| `SIGNUP_PER_ADDRESS_PER_DAY` | 20 | Sign-ups per address per UTC day |
| `MAX_BLOB_MB`, `BLOB_DAYS` | 100, 30 | Largest file, days kept (daily allowance is 20 times the largest file) |
| `BLOB_QUOTA_BYTES` | 4,500,000,000 | Refuse new uploads beyond this total; one account holds at most a quarter of it |
| `SENDER_PER_DAY` | 6000 | Stored messages per account and UTC day (one per receiving device) |
| `MAILBOX_LIMIT`, `MAILBOX_SHARE` | 10,000, 5,000 | Messages that wait for one phone at most, and how many of them may be from one sender |
| `MAIL_QUOTA_BYTES` | 400,000,000 | No new stored messages once the `Home` database is larger |
| `FILE_SHARDS` | 16 | Number of `Files` objects |
| `TURN_MONTHLY_GRANTS` | 300 | Cloudflare TURN credentials per month at most |
| `TURN_TTL_SECONDS` | 3600 | Credential life |
| `EXPRESS_MONTHLY_GRANTS` | 5000 | How often ExpressTURN is handed out in a month at most (1,000 GB, no card: 200 MB for each time) |
| `RESERVE_MONTHLY_GRANTS` | 100 | How often the reserve at Metered is handed out in a month at most (500 MB) |
| `METERED_HOST` | from `metered=` in `brand.properties` | The address of our app at Metered |
| `STUN_URLS` | `stun:stun.cloudflare.com:3478` | Always returned |
| `CLOCK_ALLOWANCE_MS`, `CLOCK_GRACE_MS`, `ABSENT_MS`, `NUDGE_AFTER_MS`, `BOT_DELAY_MS`, `LOOK_MS` | 2250, 1500, 120000, 86400000, 900, 1900 | Game timing |
| `PAIR_LIFE_MS`, `PAIR_WAIT_MS` | 300000, 25000 | Pairing box |
| `NO_LIMITS`, `TEST_HOOKS` | false | Tests and the local dev server only |
| secrets `ADMIN_TOKEN` | none | Admin door; absent means `/admin/*` is 404 |
| secrets `EXPRESSTURN_USERNAME`, `EXPRESSTURN_PASSWORD` | none | The first relay (free.expressturn.com, port 3478, UDP and TCP). One fixed name and password: `/v1/turn` gives them to signed-in accounts only; they stand in no log. After a leak: a new password in its dashboard, the secret set again, the service deployed |
| secret `METERED_SECRET_KEY` | none | The reserve for voice calls that find no way: `/v1/turn?reserve=1`. The key itself never leaves the service; phones get a credential that ends after two days |
| secrets `TURN_KEY_ID`, `TURN_KEY_TOKEN` | none | Cloudflare Realtime TURN, used when there is no ExpressTURN; without any relay `/v1/turn` returns STUN only |
| secret `FCM_KEY` | none | Google's key for waking phones; without it `PUT /v1/wake` answers 409 |
| secret `BACKUP_KEY` | none | The owner's public key; without it there is no backup of the service |

The owner's numbers (`src/numbers.ts`, page in `src/numberspage.ts`): `GET /numbers`, `GET /v1/numbers`; `node recovery.mjs numbers HOST` makes the private link.

Admin (bearer `ADMIN_TOKEN`): `POST /admin/invite {uses,days,admin}`, `GET /admin/accounts`, `DELETE /admin/accounts/{id|handle}`, `GET /admin/stats`, `GET /admin/files`, `GET /admin/meter`, `POST /admin/meter/reset`, `GET /admin/integrations`, `GET /admin/files`, `GET /admin/backup`, `POST /admin/restore`. `/admin/test/*` exists only with `TEST_HOOKS`.

## Deploying (needs a Cloudflare account)

Normally the workflow `.github/workflows/service.yml` does it: on a push to `main` that changes `cloud/**`, and by hand. It needs the repository secret `CLOUDFLARE_API_TOKEN` (template "Edit Cloudflare Workers"), runs `npm run check` and `npm test`, then `node deploy.mjs`. `deploy.mjs` finds the account, creates a `workers.dev` name if there is none, deploys the Worker `private-relay` with the name, version and scheme from `brand.properties`, stores the optional secrets `ADMIN_TOKEN`, `EXPRESSTURN_USERNAME`, `EXPRESSTURN_PASSWORD`, `METERED_SECRET_KEY`, `TURN_KEY_ID`, `TURN_KEY_TOKEN`, `BACKUP_KEY` and `FCM_KEY` if they are set as repository secrets, waits until `/v1/server` answers, and writes the address into `server=` of `brand.properties`. If that changed, the workflow commits it and starts the app build. Steps: [DEPLOYMENT_GUIDE](../docs/DEPLOYMENT_GUIDE.md).

By hand, from this folder:

```
npm ci
CLOUDFLARE_API_TOKEN=... npm run deploy
```

Optional: `CLOUDFLARE_ACCOUNT_ID` (needed if the token reaches several accounts), `ADMIN_TOKEN`, `TURN_KEY_ID`, `TURN_KEY_TOKEN`. The service has been deployed to a real account this way since 24 December 2026.

The deployed Worker has a normal certificate; the app trusts public certificates and no pinned key.

## Tests

`npm run check` (types), `npm test` (<!--n:service-->468<!--/n--> tests; one process, runs the bundled Worker in Miniflare/workerd, nothing leaves the machine), `npm run dry-run` (wrangler bundle check, no upload). Set `WRANGLER_SEND_METRICS=false`. The Android tests (`:core`, `:app`) start the real service through `dev-server.mjs`; that needs Node 22 or newer and `npm ci` in this folder.

`node dev-server.mjs serve --data DIR` reads `DIR/config.json` (`name`, `listen`, `publicHost`, `maxAttachmentMB`, `attachmentDays`), serves TLS with a self-signed certificate on `listen`, keeps data in `DIR/state`, and stops on SIGINT/SIGTERM. `node dev-server.mjs invite --data DIR [-uses 1] [-days 7] [-admin]` prints an invitation link (`relayapp://join?c=&h=&n=&p=`, `p` the key pin of the self-signed certificate) and needs the server running. Dev settings: proof of work off unless `DIR/config.json` sets `"powDifficulty"`, no per-address limits. A test build of the app names it with `-Pserver=host:port -PserverPin=<key>`.

## Behaviour worth knowing

- Open sign-up is on by default; largest file 100 MB, sent by the phone in pieces of 8 MB.
- A message for a connected phone is not stored: `Home` hands it over and waits up to `HAND_MS` (2.5 s) for the confirmation. Without one it is stored under the same id, and that phone is not waited for again until it confirms something. The sender is answered only after one of the two.
- A file leaves as soon as every phone on its list (`due`: those its message was addressed to) has said `got` or was removed. `BLOB_DAYS` (30) is only for files that somebody has not fetched.
- Unknown path answers JSON `{"error":"not_found"}`, wrong method `405 method_not_allowed`.
- Mailbox duplicate check covers the last hour of the queue, not the whole queue. Message ids are time based.
- The daily file allowance resets at UTC midnight. Unfinished uploads are dropped after 2 days; a broken upload keeps what arrived and answers `400 upload_interrupted`. Files are removed by a daily alarm.
- Deleting an account removes its files asynchronously.
- No server keepalive: the client's own pings keep the socket; per-minute limits restart when the object is evicted.
- Pairing long polls keep the object awake while waiting (up to 25 s), so the box is cheap but not free.
- `GET /v1/server` says `turn: true` only when the secrets of ExpressTURN or of Cloudflare's relay are set and its month is not used up; else `GET /v1/turn` returns STUN only, and the app offers no hidden-address calls. The reserve does not count as a relay there: it is for voice calls only.
- A deployment tries ExpressTURN's name and password for real (`relaytry.mjs`) and asks Metered how much of the month is used. What is wrong there is said ("WEAK") and does not hold the deployment back.
- Tokens are `account.device.secret`; clients treat them as opaque.

## The real service

Deployed on 24 December 2026. `node test/probe.ts https://<address>` lets two pretend phones use it once and deletes their accounts again. Result of that day, from one office line: sign-up of two accounts 1.5 s, a message on the other phone after 0.34 s, a message kept for a phone that was away, a file of 0.3 MB and one of 12 MB there and back unchanged (1.8 s and 10.1 s), a whole game with the same score on both sides, a game against three computer players (their moves run from the alarm).

`node look.mjs` (or the Service workflow with "look") shows the errors of the running service for half a minute. It prints no addresses and nothing about people.

## Not verified on the real service

Billing counts (what Cloudflare counts as a row, a request or a WebSocket message); real hibernation and eviction timing (locally the object state is cleared by a test hook and by restarting the runtime); the `apac` placement; the real Realtime TURN API (mocked); Worker CPU time per request; memory use with 100 MB uploads; many phones at the same time. The local runtime is Miniflare 5.20261217.1 (workerd 1.20261217.1, compatibility date 2026-08-01); `wrangler` 4.177.0 bundles the Worker (164 KiB, 44 KiB gzipped).
