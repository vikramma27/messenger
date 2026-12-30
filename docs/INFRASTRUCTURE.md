# Infrastructure

| Part | Where | Needs |
|---|---|---|
| Service | Cloudflare Workers and Durable Objects (SQLite), free plan, location hint `apac` | a free Cloudflare account, no card; deployed by the workflow `service.yml` |
| Website | GitHub Pages | nothing |
| Builds, deployment and downloads | GitHub Actions and Releases | a GitHub account |
| Map pictures and place search | OpenStreetMap, only when "Maps" is on | nothing |
| A person's own encrypted copy | Blomp, Google Drive or another cloud, only when that person switches it on; with Blomp the chats can lie in Google Drive as well | that person's account there |
| Waking a phone | Google's Firebase Cloud Messaging, only an empty signal | the Maintainer's free Firebase project (secrets `FCM_KEY`, `GOOGLE_SERVICES`) |
| Calls between phones that cannot reach each other | ExpressTURN (free plan, 1,000 GB a month), and for voice calls a small reserve at Metered (free plan, 500 MB a month) | the Maintainer's free accounts, no card (secrets `EXPRESSTURN_USERNAME`, `EXPRESSTURN_PASSWORD`, `METERED_SECRET_KEY`) |

There is no other server: no machine at home, no database server, no media server, no domain needed. The service answers on a `workers.dev` address that is written into `brand.properties` and built into the app.

## Inside the service

| Object | Count | Holds |
|---|---|---|
| `Home` | 1 | accounts, devices, keys, invitations, mailboxes, game rooms, pairing boxes, counters |
| `Files` | 16 (`FILE_SHARDS`) | file bytes in rows of at most 1 MiB, chosen by the file id |

Ports and certificates are Cloudflare's: HTTPS and WSS on 443 with public certificates. Calls go phone to phone; the service only hands out STUN addresses and, if the secrets of a relay are set, the way to it.

## Limits

Limits are per UTC day and end at 00:00 UTC. When one is reached the service stops answering for that kind of request; nothing is charged. Figures measured per action, and what they allow, are in [cloud/README.md](../cloud/README.md#cost-of-everyday-actions-measured).

| Limit | Value | Set by |
|---|---|---|
| Durable Object requests a day | 100,000 (WebSocket messages count 1 in 20, pings not at all) | Cloudflare free plan, as cited in cloud/README.md |
| Rows written a day / read a day | 100,000 / 5,000,000 | Cloudflare free plan, as cited there |
| Messages per account and day | 6,000 stored, each 8 KB of a message as one; one handed straight to a connected phone counts a tenth; what else is written counts too | `SENDER_PER_DAY` |
| Message database size | 400,000,000 bytes | `MAIL_QUOTA_BYTES` |
| All files together | 4,500,000,000 bytes; one account at most a quarter | `BLOB_QUOTA_BYTES` |
| Largest file on the service; per account and day | 100 MB; 2 GB (larger ones, up to 2 GB each, go straight from phone to phone and never touch it) | `MAX_BLOB_MB`; 20 times that |
| Time a message or file waits for a phone that has not fetched it | 30 days (messages: also at most 10,000 for each device, 5,000 of them from one sender) | `BLOB_DAYS`; `MAILBOX_LIMIT`, `MAILBOX_SHARE` |
| How often one sender can have one phone woken through Google | 60 times quickly, then once a minute; for a call 10 times quickly, then once in three minutes | `SENDER_WAKES`, `SENDER_URGENT` in `cloud/src/wake.ts` |
| Accounts | 2,000; 20 new ones per internet address and day | `ACCOUNT_CEILING`; `SIGNUP_PER_ADDRESS_PER_DAY` |
| Relays handed out a month | ExpressTURN 5,000, Metered 100, Cloudflare's own (not set up) 300 | `EXPRESS_MONTHLY_GRANTS`, `RESERVE_MONTHLY_GRANTS`, `TURN_MONTHLY_GRANTS` |

Not verifiable without a real account: how Cloudflare counts rows, how soon an idle object hibernates, Cloudflare's own TURN interface (not set up), and CPU time with 100 MB uploads.

## Storage

Messages for connected phones are not stored at all, others leave when they are delivered, so `Home` stays small. A file leaves as soon as everybody it was sent to has it, usually within a minute. Only files somebody has not fetched stay, for 30 days at most; about 900 of 5 MB fit at the same time.

Old photos and videos live on the phones. If one phone has lost a file, it asks the others of the chat, and one that has it sends it again through the service.

## Watching it

`GET /healthz` answers `{"status":"ok"}`. With the `ADMIN_TOKEN` secret, `GET /admin/stats` shows accounts, waiting messages, files, how often each relay was handed out and the wake-up signals sent, and `GET /admin/meter` the rows and requests counted since the object started. The app shows "Not connected" when the service cannot be reached; messages wait on the phone and are sent later. The workflow `service.yml` checks `/v1/server` after each deployment.

## Backups

The service: the first backup was made on 26 December 2026 and put back into an empty service on another computer, every row the same (28 accounts, 28 devices, 4 scores). Since then the workflow `backup.yml` makes one every day (02:17 UTC, GitHub may be late) and puts it into a private repository of its own, never into this one, which is public. Its deploy key reaches only that repository. `scripts/keep_backup.py` lets go of files older than 90 days, but of none when the new one is less than half as large as the last ones: then the run turns red after it has saved it. GitHub reports a red run by e-mail. The service has locked each one to the owner's public key (`BACKUP_KEY`, RSA-OAEP 3072 with AES-256-GCM); it holds accounts, phones and their public keys, invitations, game scores, the sums of each day and the half keys of the copies in people's own clouds, not messages or files. `cloud/recovery.mjs` opens and restores it, and `scripts/recover.sh` / `scripts/recover.ps1` put a lost service back from nothing (see the deployment guide, "Recovery"). Tested in `cloud/test/recovery.test.ts` and `scripts/checks/backups_are_kept.py`, against a service on the build computer, the first script also from start to end with stand-ins (`recover.test.ts`).

The phones: every phone keeps its own chats and can make an encrypted backup (daily when switched on), into a folder on the phone, or into the person's own Google Drive, Blomp or another cloud (WebDAV) (see [SECURITY_ARCHITECTURE](SECURITY_ARCHITECTURE.md#the-copy-in-google-drive)). When the service no longer knows an account (lost without a backup), the phone offers "Open a new account with these chats": the chats, contacts and groups stay, and contacts learn the new account by themselves because the safety code stays the same (tested in `MovedTest`). Contacts with an older app have to connect again.
