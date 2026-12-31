# Deployment guide

There is no server to run at home. The app talks to one service on Cloudflare's free plan. The Maintainer deploys it once; everybody else installs the app.

The service was deployed this way on 24 December 2026 and checked with two pretend phones: see [the real service](../cloud/README.md#the-real-service) and [what is not verified](../cloud/README.md#not-verified-on-the-real-service).

## For people who use the app (Local User)

1. Get the app from the [website](https://vikramma27.github.io/wagtongue-app/) with the phone, open the file and allow the installation. **Invited?** Then open the invitation instead: its page has the same button, and the app finds the invitation by itself at its first start.
2. Tap **Begin**, make your mark, choose a name and a handle. The phone solves a short puzzle (a fraction of a second to some seconds) and you are in. No invitation, phone number, e-mail or password.
3. Write down the recovery key when the app offers it. It is the only way to move the account to a new phone from a backup.
4. Add a friend: **Invite somebody** shows a link and a QR code for one person. The other person opens the link. Whoever has no app yet gets it there; after the first start the two of you are connected. If the invitation was not found by itself: open the link again, or **I have an invitation** and paste it. An invitation only connects two people; it is not needed to join.

To be sure a file is the real app: its certificate has the SHA-256 in [brand.properties](../brand.properties) (`cert`); `apksigner verify --print-certs` shows it. Android itself refuses an update signed with another one.

Other ways in: **Restore from a backup** (backup file and recovery key, or the copy in your own Google Drive, at Blomp or at another cloud, and its code of six digits) and **Link to my other phone** (up to five phones for one account).

## For the Maintainer (one time, about twenty minutes)

You need a GitHub repository with this code and a free Cloudflare account (no card).

1. **Cloudflare account.** Sign up at cloudflare.com. Open "Workers & Pages" once in the dashboard so that the account has a Workers area.
2. **API token.** My Profile › API Tokens › Create Token › template **Edit Cloudflare Workers**. Copy the token once.
3. **GitHub secret.** Repository › Settings › Secrets and variables › Actions › New repository secret: name `CLOUDFLARE_API_TOKEN`, value the token.
4. **Run the workflow.** Actions › **Service** › Run workflow (it also runs on every push to `main` that changes `cloud/`). It tests the service, deploys it as the Worker `private-relay`, creates a `workers.dev` name if the account has none, waits until `/v1/server` answers, and writes the address into `server=` of `brand.properties`. If the address was new, the workflow commits that line to `main` and starts the app build. If the token is missing it only prints a warning and deploys nothing.
5. **Check.** Open `https://<address>/healthz`: it answers `{"status":"ok"}`. If the line in `brand.properties` is missing or wrong (for example the commit could not be pushed), set `server=<address>` by hand and build again. The address is built into the app: a new address needs a new APK.
6. **Build and hand out the app.** The `Build` workflow makes the APK. Put it into a release of the repository that `download=` in `brand.properties` names, under exactly the file name that stands there: the website and every invitation lead to that file of the newest release.

### Optional: calls behind strict networks (TURN)

Calls always get STUN. Without a relay two phones behind strict mobile networks may fail to connect a call. In use are ExpressTURN and Metered: the secrets `EXPRESSTURN_USERNAME`, `EXPRESSTURN_PASSWORD` and `METERED_SECRET_KEY`, see [cloud/README.md](../cloud/README.md). Cloudflare's relay is the other way, for a service without ExpressTURN: in the Cloudflare dashboard create a Realtime TURN key, then add two more repository secrets, `TURN_KEY_ID` and `TURN_KEY_TOKEN`, and run **Service** again. The service hands out at most 300 TURN credentials a month (`TURN_MONTHLY_GRANTS`) so that Cloudflare's free 1,000 GB is not passed; after that calls fall back to STUN. Before each deployment `deploy.mjs` asks Cloudflare for one credential with the two secrets: a refused or missing one stops the deployment with the reason, it is never left out in silence. The running service keeps the last refusal; `node cloud/recovery.mjs check <address>` (or `npm run integrations -- <address>` in `cloud/`) shows it with the state of every optional part. The TURN interface was tried only against a stand-in, not against the real Cloudflare.

### Optional: the admin door

Add the repository secret `ADMIN_TOKEN` (a long random text) and run **Service** again. Without it `/admin/*` answers 404. With it, from any computer:

```sh
curl -H "Authorization: Bearer $ADMIN_TOKEN" https://<address>/admin/stats
curl -H "Authorization: Bearer $ADMIN_TOKEN" https://<address>/admin/accounts
```

### Optional: no permanent notification (Google's wake-up signal)

Without it the app keeps its own line open and shows a quiet notification for that. With it Google wakes the phone; the signal is empty. Free, no card.

1. In the [Firebase console](https://console.firebase.google.com) make a project, without Analytics.
2. Add an Android app with the `id` of `brand.properties`, then a second one with the same id and `.debug`. Download `google-services.json` after the second.
3. Project settings, Service accounts, **Generate new private key**: a second file.
4. Two repository secrets with the whole content of the files: `GOOGLE_SERVICES` (the first) and `FCM_KEY` (the second). Then delete both files; the second one is like a password.
5. Run **Service** and **Build**. The step "Wake-up signal through Google" says whether both fit together and Google takes the key.

### Settings

Plain variables in `cloud/wrangler.jsonc`; a push to `main` applies them. The full table is in [cloud/README.md](../cloud/README.md#configuration). The ones people ask about:

| Key | Default | |
|---|---|---|
| `OPEN_SIGNUP` | `true` | `false`: joining needs an administrator invitation from `POST /admin/invite` |
| `ACCOUNT_CEILING` | 2,000 | open sign-up stops at this many accounts (`403 signup_full`) |
| `POW_DIFFICULTY` | 16 | bits of proof of work at sign-up; 0 turns it off |
| `SIGNUP_PER_ADDRESS_PER_DAY` | 20 | accounts per internet address and UTC day |
| `MAX_BLOB_MB`, `BLOB_DAYS` | 100, 30 | largest file, days a file or message waits |
| `SENDER_PER_DAY` | 6000 | stored messages per account and UTC day; each 8 KB count as one, other writing counts too |
| `MAILBOX_LIMIT` | 10,000 | messages that wait for one phone at most; beyond that only this phone gets no more |
| `MAILBOX_SHARE` | 5,000 | messages of one sender that wait for one phone at most, so that nobody can fill somebody's box and keep the others out |
| `MAIL_QUOTA_BYTES` | 400,000,000 | no new stored messages beyond this database size |
| `BLOB_QUOTA_BYTES` | 4,500,000,000 | no new uploads beyond this total; one account may hold a quarter |

## Update

- **The service:** change `cloud/` and push to `main`. The workflow tests first; if a test fails nothing is deployed. Data stays.
- **A new version for everybody:** a release needs two files beside each other, the installer `wagtongue.apk` and `update.json` (version, number, size, SHA-256, oldest Android, a few lines of news). Apps from 1.9.0 on look for that file every few hours. On Android 12 and newer they can install by themselves after one permission; Android 8 to 11 ask for one touch each time. The number (`versionCode`) must be higher than before and the signature the same, or phones refuse it.
- **The app:** install the new APK over the old one; nothing is lost.
- **The address:** it cannot be changed in the app. If the service gets a new address, build and hand out a new APK.

## Remove an account

A person can delete their own account in the app: Settings › Delete my account. The Maintainer can remove one with the admin door:

```sh
curl -X DELETE -H "Authorization: Bearer $ADMIN_TOKEN" https://<address>/admin/accounts/<handle-or-id>
```

The account's files are removed a little later, not at once.

## When a limit is reached

On the free plan Cloudflare stops the service until 00:00 UTC; nothing is charged. The service has limits of its own, so that one account cannot use up the day for everybody. All answer `507 quota_exceeded` and the app says "The free service has reached its limit for now."

| Seen | Meaning | Do |
|---|---|---|
| Messages from one account fail, others work | that account sent 6,000 messages today to phones that were away (or 60,000 to connected ones) | wait for 00:00 UTC |
| Nobody can send; messages already waiting still arrive | the message database is over 400,000,000 bytes | it falls as messages are delivered (each waits 30 days at most); check `/admin/stats`; remove accounts that are no longer used |
| Photos and files fail, text works | all files together reached 4,500,000,000 bytes, or this account holds a quarter of it, or sent more than 2 GB today | files leave when everybody has them, after 30 days at the latest; deleting a message for everybody frees its file at once |
| Everything fails for some hours | Cloudflare's daily allowance is used up | wait for 00:00 UTC |
| "The service takes no new accounts" | 2,000 accounts, or `OPEN_SIGNUP` is off | raise `ACCOUNT_CEILING` (and watch the daily allowance) |
| "Too many accounts were opened from this internet connection today", or "Too many tries", at sign-up | 20 accounts from one internet address today, or too many tries in a minute | wait; the day limit ends at 00:00 UTC |

### Optional: the owner's numbers

Downloads, accounts and active accounts stand on a private page of the service. It needs an `ADMIN_TOKEN` of 24 characters or more. On your own computer, in `cloud/`, with `ADMIN_TOKEN` set in the environment:

```
node recovery.mjs numbers <address>
```

This writes `numbers-link.html` into your home folder (or the file you name as the second word): the link to open on the computer and a square code for the phone's camera. Each device remembers the link. Whoever has it sees the sums and can do nothing else; a new `ADMIN_TOKEN` ends it. Accounts whose handle is one that `scripts/device` makes are left out and their number is shown.

### Optional: backups of the service

1. On your own computer, in `cloud/`: `node recovery.mjs key` makes `backup-public.jwk` and `backup-private.jwk`.
2. Put the content of `backup-public.jwk` into the repository secret `BACKUP_KEY` and run **Service** again.
3. Keep `backup-private.jwk` off this computer and off GitHub: on a USB stick and in a password manager. Without it no backup can be opened; with it anyone can.

4. Make a second repository that is **private** and holds nothing else, with one commit on `main`. Make a key for it (`ssh-keygen -t ed25519 -N "" -f key`), add `key.pub` there as a deploy key with write access, put the content of `key` into the secret `BACKUP_DEPLOY_KEY` of this repository and `owner/name` of the second one into its variable `BACKUP_REPO`. Delete both files. The key reaches that one repository and nothing else.

The workflow **Backup** runs every day (it needs `ADMIN_TOKEN` too) and puts the locked file into the private repository; from a public one anybody could fetch it. The service locks the backup to your public key before it leaves Cloudflare, and only the locked file is kept, for 90 days. A backup holds the accounts, their phones and public keys, open invitations, game scores, the sums of each day and the half keys of the copies in people's own clouds; not waiting messages or files, which are end-to-end locked, short-lived, and sent again by the phones. `node recovery.mjs open FILE backup-private.jwk` shows what one holds.

Cloudflare's own point-in-time recovery of Durable Objects keeps 30 days, but only inside the same Cloudflare account and Worker: it is gone with a closed account or a deleted Worker, so it does not replace this backup.

## Recovery

| What was lost | Do |
|---|---|
| Your computer | Nothing runs on it. Clone the repository on any computer; the secrets are in GitHub. Keep using the workflows. |
| The service is broken or was deleted | Run `scripts/recover.sh` (Linux, macOS) or `scripts\recover.ps1` (Windows). It checks the optional parts, deploys anew, sets the secrets, checks that every step of the stored part was taken (`stored part: all N steps taken`) and, given `BACKUP.json PRIVATE.jwk`, puts the accounts back. |
| The Cloudflare account | Make a new free account and an API token, then run the same script with the token, the newest backup (from the workflow **Backup**) and `backup-private.jwk`. The address changes: commit `brand.properties`, the workflow **Build** makes the app with it, install it over the old app. |
| The backups or the private key | The service starts empty. Each phone says that the service no longer knows its account and offers to open a new one with its chats ("Open a new account with these chats"); contacts learn it by themselves. |

A restore goes only into a service without accounts, so nothing present is overwritten. Phones sign in again with their own keys; messages that were waiting come again from the phones that sent them. The parts were tested against a service on the build computer (`cloud/test/recovery.test.ts`), `recover.sh` from start to end only with stand-ins (`recover.test.ts`), `recover.ps1` not at all. A real backup of the live service was put back into an empty service on another computer on 26 December 2026. Nothing was tried against a real loss of a Cloudflare account.

## When something does not work

| Seen | Do |
|---|---|
| "Not connected" | Open `https://<address>/healthz` in the phone's browser. No answer: the service is stopped for today, or it was never deployed. |
| Workflow warns "CLOUDFLARE_API_TOKEN is not set" | Add the secret (step 3). |
| Workflow: "The token reaches N accounts" | Make a token for one account, or set `CLOUDFLARE_ACCOUNT_ID`. |
| Workflow: no `workers.dev` name could be made | Open "Workers & Pages" once in the dashboard, run again. |
| Deployed, but `/v1/server` does not answer | A new `workers.dev` name can take some minutes. Run the workflow again. |
| "This invitation is not for this app" | The link names another service. Ask for a new one from a person who uses the same app version. |
| Calls connect at home but not outside | TURN is not set up (see above). |
| Messages arrive late | On the phone, Settings has a "Battery saving" line that shows whether Android lets the connection stay open. Some makers stop apps in the background. |
