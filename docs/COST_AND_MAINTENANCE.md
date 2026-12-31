# Cost and maintenance

**Fixed monthly cost: ₹0.** Nothing in the app or the service needs a paid service, a subscription or a card. On the free plan the limits stop the service until 00:00 UTC; they do not charge. 

What costs money and is not software, and is therefore not in the ₹0:

| What | How much |
|---|---|
| The phones and their internet access | what the people pay anyway |
| Electricity | charging the phones, and the Maintainer's computer while it is used; no computer has to stay on |
| Hardware | none is needed. By choice: a USB stick for the keys, a second phone to try things out |
| Google Play | USD 25 once, only if the app is ever put there |

## Every outside dependency

| What | Used for | Cost | If it goes away or starts to cost |
|---|---|---|---|
| Cloudflare Workers and Durable Objects (SQLite storage), free plan | the service: accounts, messages, files, games | free; limits per day (see [cloud/README.md](../cloud/README.md#capacity-on-the-free-plan)); nothing is charged when they are reached | the code is TypeScript and also runs on a computer through Miniflare (the tests do this); another host would need work, and the address in the app would change. Messages wait on the phones meanwhile |
| ExpressTURN | calls of two between phones that cannot reach each other directly, and calls with the address hidden | free plan, no card, 1,000 GB a month; the service hands it out at most 5,000 times a month | the reserve below helps voice calls; other such calls may fail until the next month |
| Metered | a small reserve for voice calls of two that find no other way | free plan, no card, 500 MB a month; the service hands it out at most 100 times a month | such calls may fail until the next month |
| Cloudflare Realtime TURN, not set up; only used when there is no ExpressTURN | calls between phones that cannot reach each other directly | free up to 1,000 GB a month; the service hands out at most 300 credentials a month | calls then use STUN only and may fail behind strict mobile networks |
| Cloudflare STUN (`stun.cloudflare.com`) | finding a way for calls | free | any other public STUN address (`STUN_URLS`) |
| Firebase Cloud Messaging (Google) | waking a phone whose line is closed | free on the Spark plan ([prices](https://firebase.google.com/pricing)), no card; 1 request for each wake-up | the app's own line with its quiet notification ("Without Google"), or a check every 15 minutes |
| Google Drive (Drive API), by the person's choice | their own encrypted copy, in their own Drive | free: the room is the person's own (15 GB without paying), the API costs nothing within its limits ([prices](https://developers.google.com/workspace/guides/quota-pricing)); no billing account is linked | the encrypted file in a folder |
| Blomp (`authenticate.blomp.com`, `storage.blomp.com`, `dashboard.blomp.com`), by the person's choice | their own encrypted copy, in an account of their own there | free for the service: the app talks to the place itself. Blomp gives 40 GB without paying; a free account wants a sign-in once in 12 months, and the app reminds of it. The way in is the common one of OpenStack (Keystone and Swift) | the chats can lie in Google Drive as well, and the same code opens them there; Google Drive, another cloud, or the encrypted file in a folder |
| Koofr (`app.koofr.net`), InfiniCLOUD, or any other place that speaks WebDAV, by the person's choice | their own encrypted copy, in an account of their own there | free for the service: the app talks to the place itself. Koofr gives 10 GB without paying and says that it asks for no card ([prices](https://koofr.eu/pricing)); InfiniCLOUD gives 20 GB, its [terms](https://infini-cloud.net/en/provision.html) ask for a name, an e-mail address and a password, and speak of billing only for a paid plan (read on 27 December 2026; no account was opened to try it, and new ones have to wait for a place) | Google Drive, or the encrypted file in a folder |
| GitHub, repository | source, builds, deployment of the service | free. For a public repository Actions is not limited in minutes; for a private one 2,000 minutes a month and 500 MB; when used up builds wait, nothing is charged as long as no spending limit is set | build and deploy on a PC with `scripts/setup` and `node cloud/deploy.mjs` |
| GitHub Pages | website; 17 packs of moving stickers (`site/stickers`, 7.5 MB together), each only when a person loads it, and `stickers/noto.zip` (4.5 MB) for versions up to 1.9.2 | free (public repository) | any web space; the site is plain files. Without the file the app says that it could not be loaded, all other stickers stay |
| GitHub releases | the installer (40 MB) and `update.json`; apps from 1.9.0 on look there every few hours | free, no account needed to download | the installer by hand from the website; the address is made from `download` in the brand file |
| OpenStreetMap (tile and search servers) | map pictures and place search, only when "Maps" is on | free; their [tile policy](https://operations.osmfoundation.org/policies/tiles/) and [search policy](https://operations.osmfoundation.org/policies/nominatim/) apply (see [below](#openstreetmap-the-tile-policy-point-by-point)) | switch "Maps" off: positions are sent as numbers |
| huggingface.co | the list of language models that fit phones (asked for on the assistant's settings page, at most once a day) and the one-time download of one, only if somebody wants it | free, no account | the phone's own model, or no model; the addresses are in two places (`ai/Catalogue.kt`, and `ai/Brain.kt` for the three models that are always listed) |
| raw.githubusercontent.com (GitHub) | the one-time download of a language pack of tinyASR (33 or 39 MB), only after a yes. One download per language serves captions, spoken answers, voice messages as text and speaking to the assistant; mixed speech needs both and a part of 3.9 MB that tells them apart | free, no account | Android's own recogniser, or the buttons; the address is in `ai/TinyEars.kt` |
| AICore and ML Kit (Google) | the phone's own model | free, runs on the phone; the library is not open source | build with `-PphoneAi=false`; a downloaded model |
| Android's speech recogniser | text of voice messages and speaking to the assistant, while the language pack of tinyASR is not there | free, asks for recognition on the phone (Android 13 or newer) | the language pack of tinyASR |
| Gradle itself (services.gradle.org), Android SDK, JDK (Temurin) | the tools that build the app | free | copies already on a PC keep working |
| osv.dev (OSV) | the `weaknesses` job looks up known faults in the libraries | free | the job fails or is removed; the app is not touched |
| npm registry, Maven Central, Google Maven, Gradle Plugin Portal, Signal's Maven | libraries while building | free | Gradle and npm keep local copies |

### The ten points for the ones that matter

The other rows of the table above follow in the tables further down. "Not published" and "not checked" mean what they say.

| Point | Cloudflare (service, STUN, TURN) | GitHub (source, builds, website) | OpenStreetMap | Hugging Face |
|---|---|---|---|---|
| Setup cost | ₹0, an account without a card | ₹0, an account | ₹0, no account | ₹0, no account |
| Monthly cost | ₹0 on the free plan | ₹0 with the spending limit at 0 | ₹0 | ₹0 |
| Limits of the free offer | 100,000 requests and 100,000 written rows a day, then it stops until 00:00 UTC | 2,000 build minutes a month for private repositories | a fair-use policy, no fixed number | not published for downloads without an account |
| Storage | 5 GB; the service refuses uploads beyond 4.5 GB | 500 MB for the results of builds, deleted after some days | none used | none used |
| Bandwidth | none counted for the service; 1,000 GB a month for TURN | website: a soft limit of 100 GB a month | fair use; the app keeps pictures it has seen | not published; each model is fetched once per phone |
| Users or requests | 2,000 accounts (own limit) | one Maintainer | two tile requests at a time (own limit) | the list once a day, on the assistant's page |
| Restrictions of the interface | the code uses Durable Objects and WebSockets | builds need Actions; TURN and build secrets live there | the app must name itself; no bulk or advance loading, no offline maps, no heavy use | only models that need no account are offered |
| Can one host it oneself | yes: the same code runs in `workerd` on a computer (see [cloud/README.md](../cloud/README.md)); nobody has to | yes: `scripts/setup` builds on a PC, the site is plain files | yes, large | yes: a model is one file on any web space |
| Dependence | medium: storage and connections use Cloudflare's interfaces | low | low, two addresses in the code (tiles and search) | low, two addresses in the code |
| Long term | the free plan can change; phones keep all chats, so moving loses only accounts | the free plan can change; the source is on the Maintainer's computer too | run by a foundation | a company; downloaded models keep working |

### Waking a phone: Firebase Cloud Messaging

Checked on 25 December 2026 against Google's pages on [prices](https://firebase.google.com/pricing) and [quotas](https://firebase.google.com/docs/cloud-messaging/throttling-and-quotas).

| Point | Firebase Cloud Messaging |
|---|---|
| Setup cost | ₹0, a Google account and a project without a card |
| Monthly cost | ₹0: listed as free of charge on the Spark plan |
| Limits of the free offer | 600,000 signals a minute for a project; 240 a minute and 5,000 an hour for one phone. A project without a card cannot be charged |
| Storage | none used |
| Bandwidth | not counted; a signal holds nothing but the address of the phone |
| Users or requests | one signal for each time a closed phone has to be woken; if it does not come, the next one after 10, 20, 40 and then every 60 minutes, for a call after 30 seconds |
| Restrictions of the interface | needs Google's services on the phone. Signals that replace each other are held back after 20 in a row, so ours do not; for a phone that is off Google keeps up to 100, for a day. When wake-ups often show nothing to the person, Android may lower their priority, so read marks and typing wake nobody |
| Can one host it oneself | no; the app's own line ("Without Google") does the same with a permanent notification |
| Dependence | low: one file in the service (`wake.ts`), one in the app (`Push.kt`), and the app works without it |
| Long term | Google may change it; the own line stays in the app for that reason |

### The phone's own model and speech

| Point | AICore and ML Kit (Gemini Nano) | Android's speech recogniser |
|---|---|---|
| Setup cost | ₹0, no account or key | ₹0 |
| Monthly cost | ₹0; no fee per request, the model runs on the phone ([ML Kit GenAI](https://developers.google.com/ml-kit/genai)) | ₹0 |
| Limits of the free offer | a quota for each app; when busy or over the battery quota the app has to wait ([ML Kit GenAI](https://developers.google.com/ml-kit/genai)). The numbers are not confirmed | not confirmed |
| Storage | none of the app's own; AICore keeps the model. Its size is not confirmed | none of the app's own; size of a language pack not confirmed |
| Bandwidth | the model is downloaded by the phone; size not confirmed | a language may have to be downloaded ([SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer)); size not confirmed |
| Users or requests | only phones and tablets on Google's list; users must be 18 or older ([GenAI terms](https://developers.google.com/ml-kit/genai-terms)) | only phones with an on-device recogniser (the app asks first) |
| Restrictions of the interface | only while the app is on the screen ([ML Kit GenAI](https://developers.google.com/ml-kit/genai)); no medical use, no building of competing models, Preview models not in production ([GenAI terms](https://developers.google.com/ml-kit/genai-terms)). Google's terms say that ML Kit sends usage and performance figures and that users must be told; the app takes out the parts that send them (`AndroidManifest.xml`) ([ML Kit terms](https://developers.google.com/ml-kit/terms)) | main thread only; needs the microphone permission. The general recogniser is likely to send audio to servers ([SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer)); the app asks for the on-device one and sets [prefer offline](https://developer.android.com/reference/android/speech/RecognizerIntent#EXTRA_PREFER_OFFLINE), which a recogniser may ignore |
| Can one host it oneself | no; a downloaded model run by LiteRT-LM ([Apache 2.0](https://github.com/google-ai-edge/LiteRT-LM)) is the other way | no; it is part of the phone |
| Dependence | low: one file (`PhoneBrain.kt`), and `-PphoneAi=false` builds without it. The library is closed | low: one file (`Ears.kt`) |
| Long term | Google's prompt library is generally available, some features are experimental ([Prompt API](https://developers.google.com/ml-kit/genai/prompt/android)). Google may change it; how much notice is not confirmed | the reference page marks the two on-device calls the app uses as deprecated, with "API level 10000", and names another way ([SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer)). Check this at each yearly update |

The app uses no text-to-speech.

The preview models are offered in the app as a choice. Google's terms say that services labelled Preview cannot be used in production ([GenAI terms](https://developers.google.com/ml-kit/genai-terms)). Decide about this before a public release.

### Where libraries come from while building

| Point | Maven Central | Google Maven | Gradle Plugin Portal | npm registry |
|---|---|---|---|---|
| Setup cost | ₹0, no account to download | ₹0, no account | ₹0, no account to download | ₹0, no account to download |
| Monthly cost | ₹0 in the free tier; heavy users may have to pay ([terms](https://repo1.maven.org/terms.html)) | ₹0; a price is not confirmed | ₹0 ([terms](https://plugins.gradle.org/docs/terms)) | ₹0 ([terms](https://docs.npmjs.com/policies/open-source-terms)) |
| Limits of the free offer | a free tier set by the company; numbers not published ([terms](https://repo1.maven.org/terms.html), [429](https://central.sonatype.org/faq/429-error/)) | not confirmed | no abuse, no overload; numbers not confirmed ([terms](https://plugins.gradle.org/docs/terms)) | more than 5 million requests a month is not reasonable ([terms](https://docs.npmjs.com/policies/open-source-terms)) |
| Storage | none used by us there | none | none | none |
| Bandwidth | not published; blocks of up to 30 days, or longer for abuse ([429](https://central.sonatype.org/faq/429-error/)) | not confirmed | not confirmed | no separate figure; see requests |
| Users or requests | counted by network address or organisation, so build machines that share one can be slowed ([429](https://central.sonatype.org/faq/429-error/)) | not confirmed | not confirmed | per person or organisation |
| Restrictions of the interface | no scraping or mirroring; no commercial use without permission ([terms](https://repo1.maven.org/terms.html)) | each library has its own licence; terms for the server itself not confirmed | no scraping, no going round limits | no strain on the servers |
| Can one host it oneself | yes: a local cache or mirror of the few files used | yes: the same | yes: the same | yes: `npm` keeps a cache, a registry of one's own is possible |
| Dependence | medium: most libraries come from here | medium: the Android libraries come from here | low: build plugins only | low: tools for the service only |
| Long term | the terms can change without notice ([terms](https://repo1.maven.org/terms.html)) | run by Google ([about](https://developer.android.com/build/remote-repositories)) | Gradle may limit or stop it at any time ([terms](https://plugins.gradle.org/docs/terms)) | either side may end the agreement ([terms](https://docs.npmjs.com/policies/open-source-terms)) |

### Other things the build needs

| Point | Signal's Maven (libsignal) | Gradle, Android SDK, JDK | OSV (osv.dev) |
|---|---|---|---|
| Setup cost | ₹0, no account | ₹0; the SDK licence has to be accepted ([licence](https://developer.android.com/studio/terms)) | ₹0 |
| Monthly cost | ₹0 | ₹0: the SDK is royalty-free ([licence](https://developer.android.com/studio/terms)), Gradle is Apache 2.0 ([licences](https://docs.gradle.org/current/userguide/licenses.html)); a price for Temurin is not stated on [its support page](https://adoptium.net/support/) | a price is not confirmed |
| Limits of the free offer | not confirmed | not confirmed | no limit on requests now ([API](https://google.github.io/osv.dev/api/)) |
| Storage | none | none there; gigabytes on the build PC | none |
| Bandwidth | not confirmed | not confirmed | a reply of at most 32 MiB over HTTP/1.1 ([API](https://google.github.io/osv.dev/api/)) |
| Users or requests | not confirmed | not confirmed | once for each build |
| Restrictions of the interface | libsignal is AGPL-3.0; use outside Signal is not supported and it may change without notice ([README](https://github.com/signalapp/libsignal)) | the SDK may only be used to make apps for Android ([licence](https://developer.android.com/studio/terms)) | none stated |
| Can one host it oneself | yes: keep the files, or build libsignal from source ([README](https://github.com/signalapp/libsignal)) | yes: keep the installed copies | not needed; the job can be left out |
| Dependence | high: the encryption is built on libsignal | medium: an Android app needs these | low |
| Long term | Signal keeps it for its own app; this server's future is not promised | Google may stop or change the SDK ([licence](https://developer.android.com/studio/terms)); Java 21 builds until at least September 2031 ([Temurin](https://adoptium.net/support/)) | not confirmed |

### OpenStreetMap: the tile policy, point by point

Checked against the [tile policy](https://operations.osmfoundation.org/policies/tiles/) and the code in `ui/Map.kt`.

| The policy asks | The app |
|---|---|
| the address `https://tile.openstreetmap.org/{z}/{x}/{y}.png` | kept |
| a User-Agent that names the app, not a library's default | kept: application ID and version |
| no Referer from a native app | kept |
| obey the cache headers, or keep tiles at least 7 days; never ask to skip caches | kept: a 40 MB cache that follows the headers. Android may empty it when the phone is short of space |
| no bulk or advance loading, no offline maps | the map loads only what is on the screen. Sending a place loads the few tiles around it for the small picture in the message |
| no heavy use | two tile requests at a time |
| the attribution is visible on the map | kept on the two map pages. The small picture of a place in a message has none |
| advised: change the address without an app update | not done: the address is in the code |
| advised: a link to [report a map fault](https://www.openstreetmap.org/fixthemap) | not done |

The small picture in a message may count as a thumbnail, which needs no attribution ([attribution guidelines](https://osmfoundation.org/wiki/Licence/Attribution_Guidelines)). This is not confirmed; a credit on it would remove the doubt. The service gives no guarantee and may block an app without notice.

The place search has its own [policy](https://operations.osmfoundation.org/policies/nominatim/): at most 1 request a second for all users of the app together, a User-Agent that names the app, attribution, results kept in a cache, no search while typing, and a way to switch the service off without an app update. The app names itself, searches only when asked and keeps what the server allows to be kept. It does not itself hold to 1 request a second, and it cannot be switched off from outside.

Not used, because they cost money or see data: the rest of Firebase, Twilio, Agora, commercial map services, cloud speech, cloud AI, crash reporting, analytics, link-preview services (the sender's phone makes the preview itself).

**Google Play** is not needed. If the app should be there one day, a developer account costs USD 25 once.

## What there is to do

| How often | What | Time |
|---|---|---|
| never | database cleaning, deleting old messages and files, certificates | the service does it |
| when a limit is reached | read [the guide](DEPLOYMENT_GUIDE.md#when-a-limit-is-reached); usually wait until 00:00 UTC | 5 min |
| when a new version is out | push to `main` (service); send the APK | 5 min |
| monthly, or when the build warns | look at the `weaknesses` job, update libraries, let the tests run | 30 min |
| yearly | raise `targetSdk` to the current Android, test; check that Cloudflare's free limits are still the ones in [cloud/README.md](../cloud/README.md) | half a day |

Backups of the service are made by the workflow Backup every day and kept in a private repository, once its secrets are set. The run belongs to the code repository: free without a limit while that is public, about 60 of the 2,000 free minutes a month when it is private. Without the secrets there are none, and if the service is lost, accounts are lost with it. What people wrote is on their phones either way. See [INFRASTRUCTURE](INFRASTRUCTURE.md#backups).

## Things with a date

- Public certificates renew themselves at Cloudflare.
- The Cloudflare API token may have an expiry date, set when it was made. If the workflow fails with "did not accept the token", make a new one.
- The signing key of the app is valid for 30 years. **Keep it: without it nobody can publish an update that installs over the old app.** It is stored in the repository's secrets and in a file on the Maintainer's computer.
