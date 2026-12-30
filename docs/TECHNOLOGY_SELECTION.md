# Technology selection

What was chosen, what else was looked at, and why. Every part is free of charge (the limits of the free plans are named where they matter); licences are in [DEPENDENCY_LICENSES.md](DEPENDENCY_LICENSES.md).

| Need | Chosen | Also looked at | Why |
|---|---|---|---|
| App | Kotlin, Jetpack Compose | Flutter, React Native | Calls, picture in picture, secure hardware, biometrics, on-device AI and background work are Android APIs first. One language, smallest APK, no bridge. |
| Message encryption | libsignal 0.110 (PQXDH, Double Ratchet) | Matrix (Olm/Megolm), MLS libraries, own code | The most reviewed implementation there is. Forward secrecy, recovery after a leak, post-quantum key agreement. Own cryptography was never an option. |
| Service | TypeScript on Cloudflare Workers and Durable Objects, free plan | An own Go program on a home computer (the first version, replaced, see DECISIONS 21), Matrix Synapse, Signal server, XMPP, Firebase, Supabase | Nobody has to host anything, no card, no open ports, public certificate. Signal's server needs AWS and several paid services. Synapse needs PostgreSQL and more memory, and shows group membership and more metadata. Firebase and Supabase are not private and not free without limits. Cost: Cloudflare sees metadata, and the free plan has daily limits (see [cloud/README.md](../cloud/README.md)). |
| Service database | SQLite inside Durable Objects (one object for accounts and mail, 16 for files) | PostgreSQL, D1, R2 | Synchronous SQL next to the code, included in the free plan, no second service. R2 and D1 need more setup or a paid feature. |
| App database | Room + SQLCipher | Realm, SQLDelight | Encrypted as a whole, including the search index. Room gives checked queries, migrations and flows. |
| Files | Tink AES-256-GCM-HKDF streaming | own chunking | Readable from any position, so videos play without a plain copy on the storage. |
| Calls | WebRTC (webrtc-sdk build) in a mesh | LiveKit, Jitsi, mediasoup | A media server costs bandwidth and CPU and must be trusted or doubly encrypted. For up to 32 voices and 8 pictures a mesh works, when each picture is encoded once for all, and stays end-to-end encrypted without extra work. |
| Going through routers | STUN always; ExpressTURN, with a small reserve at Metered for voice calls (free accounts, no card) | an own TURN server (pion/turn, the first version, replaced), Cloudflare Realtime TURN (still in the service, used when there is no ExpressTURN; it asks for a card), coturn, paid TURN | No machine to keep alive. Free up to a stated amount of traffic, so the service counts how often it hands the relay out. When it is used up, some calls may not connect. ExpressTURN and Metered are tried for real at every deployment; Cloudflare's was only tried against a stand-in. |
| Waking the app | an empty signal through Firebase Cloud Messaging; without Google the own WebSocket in a foreground service, or a 15-minute check | UnifiedPush, only the own line | The own line needs a permanent notification and battery. UnifiedPush needs a second app. Google learns only that a phone was woken and when; whoever does not want that turns it off. |
| Assistant | AICore through ML Kit; LiteRT-LM with Gemma or Qwen; rules | cloud models, llama.cpp | The phone's own model costs no space. LiteRT-LM uses the graphics chip and has ready models with open licences. Cloud models cost money and see the text. |
| Speech to text | Android's on-device recogniser | Whisper | Already on the phone, no download, works for English and Tamil where Android offers it. |
| Spoken answers to a wake-up | tinyASR, on the phone | Android's recogniser (used when tinyASR cannot listen) | Works without the internet in Tamil and English; a language file of 33 or 39 MB is fetched once after a yes. |
| Playing media | Media3, Coil | own decoder | Standard, reads from an encrypted channel. |
| Website | Plain HTML, CSS and one script | site generators | Nothing to maintain, loads at once, GitHub Pages is free. |
| Build and deployment | GitHub Actions (`build.yml`, `service.yml`) | own build machine | Free quota is enough: about 25 minutes per build. The service is deployed by the same system with one token. |
| Maps | OpenStreetMap pictures and search, drawn by the app | commercial map services, an offline map | Free, no key. Costs privacy: OpenStreetMap sees the map area and the phone's address, so the setting "Maps" switches it off. |
| Scheduled messages | The phone (alarm + engine) | A timer in the service | The service would have to keep content or a key until the time (DECISIONS 23). |

## The assistant's models, measured

tasks in English, Tamil and Tanglish (`android/minds/questions.json`), each model on a GitHub computer with four cores, 25 December 2026. The answers were read and judged one by one. A phone may be slower or faster; that is not measured.

| Model | Download | Memory at most | First word | English | Tamil | Tanglish |
|---|---|---|---|---|---|---|
| Gemma 4 E2B | 2.5 GB | 1.9 GB | 0.2 to 0.8 s | good | usable: now and then a wrong day or a stray letter | too weak, not offered |
| Gemma 4 E4B | 3.5 GB | 3.5 GB | about 1 to 2 s | not measured apart, larger than E2B | good | usable, with mistakes |
| Qwen3 1.7B | 1.0 GB | 2.6 GB | 2 to 5 s | mostly right | no | no |
| Qwen3 0.6B | 0.3 GB | 1.8 GB | 0.3 to 0.5 s | often wrong, never recommended | no | no |

A model is asked only in the languages it writes well enough; otherwise the app says so. Examples in the instructions did not help Tanglish: the model copied them into its answers. Rewriting a Tanglish text changed its meaning in three of six.

**Listening.** Below Android 13, where Android has no recogniser of its own that stays on the phone, Gemma 4 writes voice messages down (`Rules.hear`, the same engine). Measured on the same kind of computer with one spoken English message of two sentences (`android/minds/sounds`): every word right, 1.5 s, 1.7 GB of memory at most. Tamil and Tanglish speech are not measured: there is no free recording of them here yet.

**Quantisation.** The offered files hold their numbers in 4 bits instead of 16 or 32, in blocks of 32 with a scale of their own, and calculate with 32 bits (`wi4b32_afp32` in the names of the Qwen files; the name of Gemma's file does not say how it was made). That makes a model about a quarter as large as with 16 bits and lets it fit a phone; the price is a little accuracy.

**Graphics chip or processor.** The app tries the phone's graphics chip first, as it writes faster and leaves the processor to the rest of the phone, and takes the processor when the chip cannot do it (`ai/Brain.kt`). All figures above were measured on a processor, as GitHub's computers have no graphics chip. How the two compare on a phone is not measured.

## Left out on purpose

- **Sealed sender.** It would hide the sender from the service, but needs a certificate service and more code. Named as a limit in the threat model.
- **A web or iPhone app.** The requirements ask for Android. The protocol documents make another client possible.
- **Analytics and crash reporting.** The app reports nothing about its use; the service only adds up sums for each day ([Decision 42](DECISIONS.md)). Errors are written to Android's own log without content.
