# Cost and maintenance

**Fixed monthly cost: ₹0.** Nothing in the app or the service needs a paid service, a subscription or a card. On the free plan the limits stop the service until 00:00 UTC; they do not charge. Costs that are not software: internet access on the phones, and Google Play's one-time fee if the app is ever put there.

## Every outside dependency

| What | Used for | Cost | If it goes away or starts to cost |
|---|---|---|---|
| Cloudflare Workers and Durable Objects (SQLite storage), free plan | the service: accounts, messages, files, games | free; limits per day (see [cloud/README.md](../cloud/README.md#capacity-on-the-free-plan)); nothing is charged when they are reached | the code is TypeScript and also runs on a computer through Miniflare (the tests do this); another host would need work, and the address in the app would change. Messages wait on the phones meanwhile |
| Cloudflare Realtime TURN, optional | calls between phones that cannot reach each other directly | free up to 1,000 GB a month; the service hands out at most 300 credentials a month | calls then use STUN only and may fail behind strict mobile networks |
| Cloudflare STUN (`stun.cloudflare.com`) | finding a way for calls | free | any other public STUN address (`STUN_URLS`) |
| GitHub, repository | source, builds, deployment of the service | free. Actions: minutes and storage are limited (private repositories 2,000 minutes a month, 500 MB); when used up builds wait, nothing is charged as long as no spending limit is set | build and deploy on a PC with `scripts/setup` and `node cloud/deploy.mjs` |
| GitHub Pages | website | free (public repository) | any web space; the site is plain files |
| OpenStreetMap (tile and search servers) | map pictures and place search, only when "Maps" is on | free; their usage policy applies and was not checked against real use | switch "Maps" off: positions are sent as numbers |
| huggingface.co | the list of language models that fit phones (asked for on the assistant's settings page, at most once a day) and the one-time download of one, only if somebody wants it | free, no account | the phone's own model, or no model; the addresses are in two places (`ai/Catalogue.kt`, and `ai/Brain.kt` for the two models that are always listed) |
| AICore and ML Kit (Google) | the phone's own model | free, runs on the phone; the library is not open source | build with `-PphoneAi=false`; a downloaded model |
| Android's speech recogniser | text of voice messages | free, runs on the phone (Android 13 or newer) | the button disappears |
| npm registry, Maven Central, Google Maven, Signal's Maven | libraries while building | free | Gradle and npm keep local copies |

### The ten points for the ones that matter

The other rows of the table above are used rarely, cost nothing and can be left out. "Not published" and "not checked" mean what they say.

| Point | Cloudflare (service, STUN, TURN) | GitHub (source, builds, website) | OpenStreetMap | Hugging Face |
|---|---|---|---|---|
| Setup cost | ₹0, an account without a card | ₹0, an account | ₹0, no account | ₹0, no account |
| Monthly cost | ₹0 on the free plan | ₹0 with the spending limit at 0 | ₹0 | ₹0 |
| Limits of the free offer | 100,000 requests and 100,000 written rows a day, then it stops until 00:00 UTC | 2,000 build minutes a month for private repositories | a fair-use policy, no fixed number | not published for downloads without an account |
| Storage | 5 GB; the service refuses uploads beyond 4.5 GB | 500 MB for the results of builds, deleted after some days | none used | none used |
| Bandwidth | none counted for the service; 1,000 GB a month for TURN | website: a soft limit of 100 GB a month | fair use; the app keeps pictures it has seen | not published; each model is fetched once per phone |
| Users or requests | 2,000 accounts (own limit) | one Maintainer | few, only while a map is open | the list once a day, on the assistant's page |
| Restrictions of the interface | the code uses Durable Objects and WebSockets | builds need Actions; TURN and build secrets live there | the app names itself; heavy use is forbidden | only models that need no account are offered |
| Can one host it oneself | yes: the same code runs in `workerd` on a computer (see [cloud/README.md](../cloud/README.md)); nobody has to | yes: `scripts/setup` builds on a PC, the site is plain files | yes, large | yes: a model is one file on any web space |
| Dependence | medium: storage and connections use Cloudflare's interfaces | low | low, one address in the code | low, two addresses in the code |
| Long term | the free plan can change; phones keep all chats, so moving loses only accounts | the free plan can change; the source is on the Maintainer's computer too | run by a foundation | a company; downloaded models keep working |

Not used, because they cost money or see data: Firebase, Twilio, Agora, commercial map services, cloud speech, cloud AI, crash reporting, analytics, link-preview services (the sender's phone makes the preview itself).

**Google Play** is not needed. If the app should be there one day, a developer account costs USD 25 once.

## What there is to do

| How often | What | Time |
|---|---|---|
| never | database cleaning, deleting old messages and files, certificates | the service does it |
| when a limit is reached | read [the guide](DEPLOYMENT_GUIDE.md#when-a-limit-is-reached); usually wait until 00:00 UTC | 5 min |
| when a new version is out | push to `main` (service); send the APK | 5 min |
| monthly, or when the build warns | look at the `weaknesses` job, update libraries, let the tests run | 30 min |
| yearly | raise `targetSdk` to the current Android, test; check that Cloudflare's free limits are still the ones in [cloud/README.md](../cloud/README.md) | half a day |

There are no backups of the service to make: it holds only accounts, messages and files that wait for a phone. If it is lost, accounts are lost with it; see [INFRASTRUCTURE](INFRASTRUCTURE.md#backups).

## Things with a date

- Public certificates renew themselves at Cloudflare.
- The Cloudflare API token may have an expiry date, set when it was made. If the workflow fails with "did not accept the token", make a new one.
- The signing key of the app is valid for 30 years. **Keep it: without it nobody can publish an update that installs over the old app.** It is stored in the repository's secrets and in a file on the Maintainer's computer.
