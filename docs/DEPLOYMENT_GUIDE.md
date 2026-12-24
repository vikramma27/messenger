# Deployment guide

There is no server to run at home. The app talks to one service on Cloudflare's free plan. The Maintainer deploys it once; everybody else installs the app.

The deployment was rehearsed against a pretend Cloudflare on a build computer, not against a real account. Nothing in this guide was run against a real Cloudflare account: see [what is not verified](../cloud/README.md#not-verified-without-a-real-account).

## For people who use the app (Local User)

1. Open the APK on the phone (`arm64` for all current phones) and allow the installation. The file is on the release page.
2. Tap **Begin**, make your mark, choose a name and a handle. The phone solves a short puzzle (a fraction of a second to some seconds) and you are in. No invitation, phone number, e-mail or password.
3. Write down the recovery key when the app offers it. It is the only way to move the account to a new phone from a backup.
4. Add a friend: **Invite somebody** shows a link and a QR code for one person. The other person installs the app, taps **I have an invitation** (or opens the link) and the two of you are connected. An invitation only connects two people; it is not needed to join.

Other ways in: **Restore from a backup** (backup file and recovery key) and **Link to my other phone** (up to five phones for one account).

## For the Maintainer (one time, about twenty minutes)

You need a GitHub repository with this code and a free Cloudflare account (no card).

1. **Cloudflare account.** Sign up at cloudflare.com. Open "Workers & Pages" once in the dashboard so that the account has a Workers area.
2. **API token.** My Profile › API Tokens › Create Token › template **Edit Cloudflare Workers**. Copy the token once.
3. **GitHub secret.** Repository › Settings › Secrets and variables › Actions › New repository secret: name `CLOUDFLARE_API_TOKEN`, value the token.
4. **Run the workflow.** Actions › **Service** › Run workflow (it also runs on every push to `main` that changes `cloud/`). It tests the service, deploys it as the Worker `private-relay`, creates a `workers.dev` name if the account has none, waits until `/healthz` answers, and writes the address into `server=` of `brand.properties`. If the address was new, the workflow commits that line to `main` and starts the app build. If the token is missing it only prints a warning and deploys nothing.
5. **Check.** Open `https://<address>/healthz`: it answers `{"status":"ok"}`. If the line in `brand.properties` is missing or wrong (for example the commit could not be pushed), set `server=<address>` by hand and build again. The address is built into the app: a new address needs a new APK.
6. **Build and hand out the app.** The `Build` workflow makes the APKs; a tag like `v1.0.0` makes a release with checksums.

### Optional: calls behind strict networks (TURN)

Calls always get STUN. Without TURN two phones behind strict mobile networks may fail to connect a call. To add it: in the Cloudflare dashboard create a Realtime TURN key, then add two more repository secrets, `TURN_KEY_ID` and `TURN_KEY_TOKEN`, and run **Service** again. The service hands out at most 300 TURN credentials a month (`TURN_MONTHLY_GRANTS`) so that Cloudflare's free 1,000 GB is not passed; after that calls fall back to STUN. The TURN interface was not tested against the real service.

### Optional: the admin door

Add the repository secret `ADMIN_TOKEN` (a long random text) and run **Service** again. Without it `/admin/*` answers 404. With it, from any computer:

```sh
curl -H "Authorization: Bearer $ADMIN_TOKEN" https://<address>/admin/stats
curl -H "Authorization: Bearer $ADMIN_TOKEN" https://<address>/admin/accounts
```

### Settings

Plain variables in `cloud/wrangler.jsonc`; a push to `main` applies them. The full table is in [cloud/README.md](../cloud/README.md#configuration). The ones people ask about:

| Key | Default | |
|---|---|---|
| `OPEN_SIGNUP` | `true` | `false`: joining needs an administrator invitation from `POST /admin/invite` |
| `ACCOUNT_CEILING` | 500 | open sign-up stops at this many accounts (`403 signup_full`) |
| `POW_DIFFICULTY` | 16 | bits of proof of work at sign-up; 0 turns it off |
| `SIGNUP_PER_ADDRESS_PER_DAY` | 20 | accounts per internet address and UTC day |
| `MAX_BLOB_MB`, `BLOB_DAYS` | 25, 30 | largest file, days a file or message waits |
| `SENDER_PER_DAY` | 6000 | stored messages per account and UTC day |
| `MAIL_QUOTA_BYTES` | 400,000,000 | no new stored messages beyond this database size |
| `BLOB_QUOTA_BYTES` | 4,500,000,000 | no new uploads beyond this total; one account may hold a quarter |

## Update

- **The service:** change `cloud/` and push to `main`. The workflow tests first; if a test fails nothing is deployed. Data stays.
- **The app:** install the new APK over the old one; nothing is lost.
- **The address:** it cannot be changed in the app. If the service gets a new address, build and hand out a new APK.

## Remove an account

A person can delete their own account in the app: Settings › Delete my account. The Maintainer can remove one with the admin door:

```sh
curl -X DELETE -H "Authorization: Bearer $ADMIN_TOKEN" https://<address>/admin/accounts/<handle-or-id>
```

The account's files are removed a little later, not at once.

## When a limit is reached

On the free plan Cloudflare stops the service until 00:00 UTC; nothing is charged. The service has three limits of its own, so that one account cannot use up the day for everybody. All answer `507 quota_exceeded` and the app says "The free service has reached its limit for now."

| Seen | Meaning | Do |
|---|---|---|
| Messages from one account fail, others work | that account sent 6,000 messages today to phones that were away (or 60,000 to connected ones) | wait for 00:00 UTC |
| Nobody can send; messages already waiting still arrive | the message database is over 400,000,000 bytes | it falls as messages are delivered (each waits 30 days at most); check `/admin/stats`; remove accounts that are no longer used |
| Photos and files fail, text works | all files together reached 4,500,000,000 bytes, or this account holds a quarter of it, or sent more than 2 GB today | files leave when everybody has them, after 30 days at the latest; deleting a message for everybody frees its file at once |
| Everything fails for some hours | Cloudflare's daily allowance is used up | wait for 00:00 UTC |
| "The service takes no new accounts" | 2,000 accounts, or `OPEN_SIGNUP` is off | raise `ACCOUNT_CEILING` (and watch the daily allowance) |
| "Too many tries" at sign-up | 20 accounts from one internet address today, or too many tries in a minute | wait; the day limit ends at 00:00 UTC |

## When something does not work

| Seen | Do |
|---|---|
| "Not connected" | Open `https://<address>/healthz` in the phone's browser. No answer: the service is stopped for today, or it was never deployed. |
| Workflow warns "CLOUDFLARE_API_TOKEN is not set" | Add the secret (step 3). |
| Workflow: "The token reaches N accounts" | Make a token for one account, or set `CLOUDFLARE_ACCOUNT_ID`. |
| Workflow: no `workers.dev` name could be made | Open "Workers & Pages" once in the dashboard, run again. |
| Deployed, but `/healthz` does not answer yet | A new `workers.dev` name can take some minutes. Run the workflow again. |
| "This invitation is not for this app" | The link names another service. Ask for a new one from a person who uses the same app version. |
| Calls connect at home but not outside | TURN is not set up (see above). |
| Messages arrive late | On the phone, Settings has a "Battery saving" line that shows whether Android lets the connection stay open. Some makers stop apps in the background. |
