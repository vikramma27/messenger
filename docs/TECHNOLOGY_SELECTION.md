# Technology selection

What was chosen, what else was looked at, and why. Every part is free of charge; licences are in [DEPENDENCY_LICENSES.md](DEPENDENCY_LICENSES.md).

| Need | Chosen | Also looked at | Why |
|---|---|---|---|
| App | Kotlin, Jetpack Compose | Flutter, React Native | Calls, picture in picture, secure hardware, biometrics, on-device AI and background work are Android APIs first. One language, smallest APK, no bridge. |
| Message encryption | libsignal 0.110 (PQXDH, Double Ratchet) | Matrix (Olm/Megolm), MLS libraries, own code | The most reviewed implementation there is. Forward secrecy, recovery after a leak, post-quantum key agreement. Own cryptography was never an option. |
| Server | One Go program | Matrix Synapse, Signal server, XMPP, Firebase, Supabase | Signal's server needs AWS and several paid services. Synapse needs PostgreSQL and more memory, and shows the server group membership and more metadata. Firebase and Supabase are not private and not free without limits. One static file runs on a Raspberry Pi with about 25 MB of memory (measured: 21 MB with two phones). |
| Server database | SQLite (modernc, no C) | PostgreSQL | A private circle has tens of people. No second process, a backup is one file, no administration. |
| App database | Room + SQLCipher | Realm, SQLDelight | Encrypted as a whole, including the search index. Room gives checked queries, migrations and flows. |
| Files | Tink AES-256-GCM-HKDF streaming | own chunking | Readable from any position, so videos play without a plain copy on the storage. |
| Calls | WebRTC (webrtc-sdk build) in a mesh | LiveKit, Jitsi, mediasoup | A media server costs bandwidth and CPU and must be trusted or doubly encrypted. For up to 6 people a mesh works and stays end-to-end encrypted without extra work. |
| Going through routers | pion/turn inside the server | coturn, paid TURN | One less program to install and to keep alive. |
| Waking the app | own WebSocket in a foreground service, 15-minute check | Firebase Cloud Messaging, UnifiedPush | FCM needs a Google project and shows Google when messages arrive. UnifiedPush needs a second app. The price is a quiet notification and some battery; the person chooses. |
| Assistant | AICore through ML Kit; LiteRT-LM with Gemma or Qwen; rules | cloud models, llama.cpp | The phone's own model costs no space. LiteRT-LM uses the graphics chip and has ready models with open licences. Cloud models cost money and see the text. |
| Speech to text | Android's on-device recogniser | Whisper | Already on the phone, no download, works for English and Tamil where Android offers it. |
| Playing media | Media3, Coil | own decoder | Standard, reads from an encrypted channel. |
| Website | Plain HTML, CSS and one script | site generators | Nothing to maintain, loads at once, GitHub Pages is free. |
| Build | GitHub Actions | own build machine | Free quota is enough: about 25 minutes per build. |

## Left out on purpose

- **Sealed sender.** It would hide the sender from the relay, but needs a certificate service and more code; the relay's owner is a member of the circle anyway. Named as a limit in the threat model.
- **A web or iPhone app.** The requirements ask for Android. The protocol documents make another client possible.
- **Analytics and crash reporting.** Nothing leaves the phone. Errors are written to Android's own log without content.
