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
- Few writes: tables are `WITHOUT ROWID`, the only secondary index is the unique handle; no "last seen" writes; tokens hold the account id so no token index exists; one-time keys are one list row per device and kind.
- Rate limits are in object memory (per minute). Lost when the object is evicted; accepted. The sign-up count per address, used login nonces and the TURN counter are stored.
- Three limits protect the free allowance. All answer `507 quota_exceeded`, and the app shows "The free service has reached its limit for now":

| Limit | Default | What it stops |
|---|---|---|
| `SENDER_PER_DAY` | 6,000 | Stored messages one account may send in a UTC day. Counted one per receiving device; typing and call signals (`ephemeral`) are not stored and not counted. One account cannot use up the daily allowance of everybody. The count is kept in memory and written to storage every 25 messages, so an evicted object may forget up to 24. |
| `MAIL_QUOTA_BYTES` | 400,000,000 | New stored messages once the `Home` database is larger than this. Messages already stored are still delivered. |
| `BLOB_QUOTA_BYTES` | 4,500,000,000 | New uploads once all files together reach this. One account may hold at most a quarter of it (1,125,000,000 bytes) at a time, and 20 times the largest file (500 MB) per UTC day. |

With `NO_LIMITS` (tests only) the per-day message count is off; the database size limit stays.

## Cost of everyday actions (measured)

Measured in workerd with the real code (`test/meter.test.ts`; rows are SQL cursor counts, plus 1 row written for every alarm set). "Worker requests" are HTTP requests from the phone; "DO requests" are Durable Object invocations (fetch, RPC, alarm, socket close); "WS in" are incoming WebSocket messages, billed 20:1.

| Action | Worker requests | DO requests | WS in | Rows read | Rows written |
|---|---|---|---|---|---|
| Sign-up (challenge + register) | 2 | 2 | 0 | 1 | 7 |
| One-to-one message sent and acknowledged | 1 | 1 | 1 | 8 | 2 |
| Group message to 10 (all online, all acknowledge) | 1 | 1 | 10 | 89 | 20 |
| 5 MB photo, uploaded once, downloaded once (message not included) | 3 | 6 | 0 | 13 | 11 |
| One game move (two players online) | 1 | 1 | 0 | 1 | 1 |
| One hour connected | 0 | 2 (connect, close) | 0 measured; 80 if each 45 s ping were a billed text message | 2 | 2 |

Not measurable here: whether Cloudflare bills the client's protocol-level pings (the Android client sends those, not text `ping`). The capacity below assumes the worst case, 80 per hour.

### Capacity on the free plan

Daily limits: 100,000 DO requests (WS messages 20:1), 100,000 rows written, 5,000,000 rows read.

- One-to-one message: 1.05 DO requests, 2 writes, 8 reads. Writes bind: **100,000 / 2 = 50,000 messages a day**. Requests allow 95,000 and reads 625,000. If every message also causes one stored receipt, expect about 25,000 chat messages. At `SENDER_PER_DAY` 6,000 one account cannot reach that alone: it takes at least nine busy accounts.
- Always-connected phones use requests: 2 each if pings are free, about 96 each if billed (80 pings x 24 h / 20). With 500 phones (the default ceiling) that is 48,000 requests, which leaves about 49,000 messages a day, still about the same.
- Group message to 10: 20 writes, **5,000 a day**.
- 5 MB photo with its message: 13 writes and 7 DO requests, so about 7,600 a day by requests and writes. Storage binds long before: 4.5 GB of files held for 30 days is about 900 photos of 5 MB, so about **30 photos a day** in steady state.
- Game move: 1 write, so up to about 100,000 moves a day (an alarm re-arm adds a write about once a minute per active room).
- Sign-up: 7 writes, so 14,000 a day; the account ceiling (500) is reached first.

## Sign-up protection

`GET /v1/server` returns `openSignup` (true while the config flag is on and the account ceiling is not reached) and `powDifficulty`. `POST /v1/accounts` needs no invitation when `openSignup` is true; an invitation still links two people. Order of checks: body, invitation (if given or required), then for non-owner invitations: proof of work, account ceiling, address limit.

Proof of work:

1. `GET /v1/accounts/challenge` returns `{"nonce":"<base64url>","difficulty":N,"expires":<ms since epoch>}`. The nonce is 32 bytes (time, difficulty, random, 16-byte HMAC), bound to the caller's address (IPv6 as /64), valid 10 minutes, usable once.
2. Find a `solution`: a string of 1 to 32 characters from `A-Za-z0-9_-`.
3. `SHA-256` of the UTF-8 text `relay-signup-v1|<nonce>|<handle>|<solution>` must start with at least `difficulty` zero bits (counted from the most significant bit of the first byte).
4. Send it in the register body as `"pow":{"nonce":"...","solution":"..."}`.

Errors: `403 pow_required` (missing, bad or foreign nonce, too easy), `403 pow_invalid` (wrong solution or nonce already used), `403 signup_full` (account ceiling), `429 signup_today` (address limit per day, kept in storage). With difficulty 0 the challenge still works and no work is needed. Default difficulty 18 bits, about 262,000 hashes on average: roughly half a second at 0.5 million hashes a second on a phone (not measured on a phone; plain Node here reaches about 185,000 a second). An invitation created with `admin` skips the work and the limits.

## Configuration

Variables in `wrangler.jsonc` (strings). Secrets are set with `wrangler secret put`.

| Name | Default | Meaning |
|---|---|---|
| `NAME`, `VERSION`, `SCHEME` | Private relay, dev, relayapp | Shown on the page and in invitations |
| `PUBLIC_HOST` | empty | Host in admin invitation links |
| `OPEN_SIGNUP` | true | Allow sign-up without invitation |
| `ACCOUNT_CEILING` | 500 | Accounts at which open sign-up stops |
| `POW_DIFFICULTY` | 18 | Leading zero bits; 0 turns the work off |
| `SIGNUP_PER_ADDRESS_PER_DAY` | 5 | Sign-ups per address per UTC day |
| `MAX_BLOB_MB`, `BLOB_DAYS` | 25, 30 | Largest file, days kept (daily allowance is 20 times the largest file) |
| `BLOB_QUOTA_BYTES` | 4,500,000,000 | Refuse new uploads beyond this total; one account holds at most a quarter of it |
| `SENDER_PER_DAY` | 6000 | Stored messages per account and UTC day (one per receiving device) |
| `MAIL_QUOTA_BYTES` | 400,000,000 | No new stored messages once the `Home` database is larger |
| `FILE_SHARDS` | 16 | Number of `Files` objects |
| `TURN_MONTHLY_GRANTS` | 300 | Cloudflare TURN credentials per month at most |
| `TURN_TTL_SECONDS` | 3600 | Credential life |
| `STUN_URLS` | `stun:stun.cloudflare.com:3478` | Always returned |
| `TURN_TIMEOUT_MS`, `AWAY_TIMEOUT_MS`, `BOT_DELAY_MS` | 60000, 20000, 900 | Game timing |
| `PAIR_LIFE_MS`, `PAIR_WAIT_MS` | 300000, 25000 | Pairing box |
| `NO_LIMITS`, `TEST_HOOKS` | false | Tests and the local dev server only |
| secrets `ADMIN_TOKEN` | none | Admin door; absent means `/admin/*` is 404 |
| secrets `TURN_KEY_ID`, `TURN_KEY_TOKEN` | none | Cloudflare Realtime TURN; without them `/v1/turn` returns STUN only |

Admin (bearer `ADMIN_TOKEN`): `POST /admin/invite {uses,days,admin}`, `GET /admin/accounts`, `DELETE /admin/accounts/{id|handle}`, `GET /admin/stats`, `GET /admin/files`, `GET /admin/meter`, `POST /admin/meter/reset`. `/admin/test/forget` exists only with `TEST_HOOKS`.

## Deploying (needs a Cloudflare account; not done here)

Normally the workflow `.github/workflows/service.yml` does it: on a push to `main` that changes `cloud/**`, and by hand. It needs the repository secret `CLOUDFLARE_API_TOKEN` (template "Edit Cloudflare Workers"), runs `npm run check` and `npm test`, then `node deploy.mjs`. `deploy.mjs` finds the account, creates a `workers.dev` name if there is none, deploys the Worker `private-relay` with the name, version and scheme from `brand.properties`, stores the optional secrets `ADMIN_TOKEN`, `TURN_KEY_ID` and `TURN_KEY_TOKEN` if they are set as repository secrets, waits until `/healthz` answers, and writes the address into `server=` of `brand.properties`. If that changed, the workflow commits it and starts the app build. Steps: [DEPLOYMENT_GUIDE](../docs/DEPLOYMENT_GUIDE.md).

By hand, from this folder:

```
npm ci
CLOUDFLARE_API_TOKEN=... npm run deploy
```

Optional: `CLOUDFLARE_ACCOUNT_ID` (needed if the token reaches several accounts), `ADMIN_TOKEN`, `TURN_KEY_ID`, `TURN_KEY_TOKEN`. The deployment was rehearsed against a pretend Cloudflare on the build computer, not against a real account.

The deployed Worker has a normal certificate; the app trusts public certificates and no pinned key.

## Tests

`npm run check` (types), `npm test` (86 tests; one process, runs the bundled Worker in Miniflare/workerd, nothing leaves the machine), `npm run dry-run` (wrangler bundle check, no upload). Set `WRANGLER_SEND_METRICS=false`. The Android tests (`:core`, `:app`) start the real service through `dev-server.mjs`; that needs Node 22 or newer and `npm ci` in this folder.

`node dev-server.mjs serve --data DIR` reads `DIR/config.json` (`name`, `listen`, `publicHost`, `maxAttachmentMB`, `attachmentDays`), serves TLS with a self-signed certificate on `listen`, keeps data in `DIR/state`, and stops on SIGINT/SIGTERM. `node dev-server.mjs invite --data DIR [-uses 1] [-days 7] [-admin]` prints an invitation link (`relayapp://join?c=&h=&n=&p=`, `p` the key pin of the self-signed certificate) and needs the server running. Dev settings: proof of work off unless `DIR/config.json` sets `"powDifficulty"`, no per-address limits. A test build of the app names it with `-Pserver=host:port -PserverPin=<key>`.

## Behaviour worth knowing

- Open sign-up is on by default; largest file 25 MB.
- Unknown path answers JSON `{"error":"not_found"}`, wrong method `405 method_not_allowed`.
- Mailbox duplicate check covers the last hour of the queue, not the whole queue. Message ids are time based.
- The daily file allowance resets at UTC midnight. Unfinished uploads are dropped after 2 days; a broken upload keeps what arrived and answers `400 upload_interrupted`. Files are removed by a daily alarm.
- Deleting an account removes its files asynchronously.
- No server keepalive: the client's own pings keep the socket; per-minute limits restart when the object is evicted.
- Pairing long polls keep the object awake while waiting (up to 25 s), so the box is cheap but not free.
- `GET /v1/server` says `turn: true` only when both TURN secrets are set; without them `GET /v1/turn` returns STUN only, and the app offers no hidden-address calls.
- Tokens are `account.device.secret`; clients treat them as opaque.

## Not verified without a real account

Billing counts (including WebSocket pings and rows), hibernation timing, the Realtime TURN API and Worker CPU time with 25 MB uploads cannot be checked without a real Cloudflare account. In detail: billing counts (what Cloudflare counts as a row, a request or a WebSocket message, and whether protocol pings count); real hibernation and eviction timing (locally the object state is cleared by a test hook and by restarting the runtime); the `new_sqlite_classes` migration and `apac` placement on the real service; the real Realtime TURN API (mocked); Worker CPU time per request; memory use with 25 MB uploads; behaviour with real TLS and the real Android client. The local runtime is Miniflare 4.20260730.0 (workerd 1.20260730.1, compatibility date 2026-08-01); `wrangler` 4.177.0 bundles the Worker (164 KiB, 44 KiB gzipped).
