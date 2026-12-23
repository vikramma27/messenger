# Cost and maintenance

**Fixed monthly cost: ₹0.** Nothing in the app or the server needs a paid service, a subscription or a card.

## Every outside dependency

| What | Used for | Cost | If it goes away or starts to cost |
|---|---|---|---|
| A computer for the relay | the server | the electricity of something that is on anyway; a Raspberry Pi uses about 3–5 W, that is 2–4 units a month | any other computer; the data moves with one file |
| Internet connection at home | reaching it | already there | a free cloud machine, or Tailscale |
| Let's Encrypt | certificate, only with an own domain | free | the server's own certificate with a pinned key (the default) |
| Domain | nothing needs one | – | – |
| GitHub, private repository | source, builds | free. Actions: 2 000 minutes a month for private repositories, storage 500 MB; when used up builds wait, nothing is charged as long as no spending limit is set | build on a PC with `scripts/` |
| GitHub Pages, public repository | website | free | any web space; the site is plain files |
| huggingface.co | one-time download of a language model, only if somebody wants it | free, no account | the phone's own model, or no model; the address is in one place (`ai/Brain.kt`) |
| AICore (Google) | the phone's own model | free, runs on the phone | a downloaded model |
| Android's speech recogniser | text of voice messages | free, runs on the phone | the button disappears |
| Maven Central, Google Maven, Signal's Maven, Go proxy | libraries while building | free | Gradle and Go keep copies |

Not used, because they cost money or see data: Firebase, Twilio, Agora, map services, cloud speech, cloud AI, crash reporting, analytics, link-preview services (the sender's phone makes the preview itself).

**Google Play** is not needed. If the app should be there one day, a developer account costs USD 25 once.

## What there is to do

| How often | What | Time |
|---|---|---|
| never | certificates, database cleaning, deleting old files, backups | the server does it |
| now and then | copy the `backups` folder to another disk | 2 min |
| when a new version is out | run the installer; send the APK | 5 min |
| monthly, or when the build warns | look at `weaknesses` in the build, update libraries, let the tests run | 30 min |
| yearly | raise `targetSdk` to the current Android, test | half a day |

## Things with a date

- The server's own certificate is valid for 20 years; the app checks its key, not its date.
- Let's Encrypt certificates renew themselves.
- The signing key of the app is valid for 30 years. **Keep it: without it nobody can publish an update that installs over the old app.** It is stored in the repository's secrets and in a file on the maintainer's computer.
