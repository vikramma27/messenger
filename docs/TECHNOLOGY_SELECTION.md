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
| Speech to text | tinyASR, on the phone; without its language file Android's own recogniser; then a model that hears | Whisper, only Android's recogniser | One download per language for captions, spoken answers, voice messages and the assistant; works from Android 8 on. See [Listening](#listening). |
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

### Listening

Measured on 31 December 2026 on GitHub's computers (four cores of an AMD EPYC), with FLEURS (Google, CC BY 4.0): people reading sentences aloud. `android/hear/measure/measure.py`, workflow Hear. "Words wrong" counts every word that is missing, added or different; in Tamil a single wrong ending makes a long word wrong, so the letters are given as well. "Speed" is how many seconds of speech are written down in one second.

| tinyASR | Recordings | Words wrong | Letters wrong | Speed |
|---|---|---|---|---|
| English, a recording | 647 | 9.2 % | 4.8 % | 91 |
| English, live | 647 | 8.5 % | 4.0 % | 5.4 |
| English, packed as a voice message | 162 | 10.4 % (live 8.5 %) | 5.8 % | 89 |
| English, with noise (10 dB) | 162 | 19.4 % (live 15.8 %) | 13.7 % | 93 |
| Tamil, a recording | 240 | 35.0 % | 12.1 % | 21 |
| Tamil, live | 40 | 32.2 % | 9.3 % | 1.8 |
| Tamil, packed as a voice message | 148 | 30.8 % (live, 40 of them: 30.8 %) | 8.7 % | 22 |
| Tamil, with noise (10 dB) | 148 | 35.3 % (live, 40 of them: 33.4 %) | 10.8 % | 21 |
| 120 sentences in one recording | 1 each | English 10.4 %, Tamil 38.4 % | 6.4 %, 20.4 % | 101, 22 |

Memory of the whole process, with the measuring itself: 110 to 160 MB, with both languages 211 MB; it does not grow with the length of what is heard, apart from the recording that the measuring holds. Silence, hiss, hum, knocks and eight tunes of the app, 30 seconds each: in English no word at all, in Tamil only "mm" for the sound of rain, which the app leaves out.

**Against the large model.** Gemma 4 E2B, 60 of the same recordings:

| | English (30) | Tamil (30) | Both languages (8) | For one sentence | Memory |
|---|---|---|---|---|---|
| Gemma 4 E2B | 9.2 % | 70.1 % | 70.3 % | 4.0 to 5.5 s | 3.1 GB |
| tinyASR | 9.2 % (all 647) | 29.1 % | 21.9 % | 0.6 s in Tamil | under 0.2 GB |

For silence and noise Gemma did not write nothing but sentences such as "I do not have access to any voice message"; the app does not take these for words. So the language file comes first. The model still writes down English below Android 13 where no file was fetched, and never Tamil on a phone that can have the file. **Not measured:** Android's own recogniser, because the computers at GitHub do not have it. Its maker publishes 11.6 % for English in ML Kit's basic kit, on another choice of FLEURS, and no Tamil. It stays the second choice, for phones without the file.

**Which way where.** Voice messages are heard as recordings: a little worse in English than live, and seventeen times faster. Speaking in English is heard live, so the words grow. Live Tamil is hardly faster than speech even there, and a phone would fall behind: when somebody speaks Tamil, the words come after each pause.

**Tanglish.** There is no language file for mixed speech, and the one free-looking collection of Tamil-English speech has no licence, so it was not used. Two tests were made from FLEURS instead: one to three English words of one person cut into a Tamil sentence of another (60), and whole sentences of both languages after each other (40). Real people pronounce English words in Tamil their own way, so this is only a hint. Errors are counted by sound, whatever the letters.

| Way | English words in Tamil: wrong | English words found | Sentences of both: wrong | Only Tamil | Only English |
|---|---|---|---|---|---|
| Tamil file alone | 32.1 % | 2 of 120 | 45.4 % | 25.0 % | 27.3 % |
| English file alone | 98.8 % | 11 of 120 | 66.6 % | 99.7 % | 6.4 % |
| Cut in pauses, each piece in the language it is judged to be | 37.7 % | 4 of 120 | 29.9 % | 28.3 % | 8.1 % |
| **The app:** surely English to the English file, everything else as Tamil, and the English file listens into the holes | 29.8 % | 40 of 120 | 29.2 % | 32.5 % | 9.8 % |

The Tamil file leaves English words out; the hole in time shows where they were, and there the English file listens. Two of three single English words are still missing, and the app says so. Whoever speaks only one language is understood better with that language chosen, so mixed speech is a choice of its own. It stands first only for somebody whose assistant answers in Tanglish. Which language a piece is was judged right for 408 of 413 whole sentences and 373 of 413 stretches of three seconds. What was heard is written in Latin letters by rules (`ai/Spoken.kt`), with the spelling of the person's own chats where the sound is the same.

**From the sound to the answer.** `HeardForRealTest` goes the whole way in the app's code, without a large model: a sentence of a real person is spoken, and the message with these words has to be found among 120 (mixed: 60). It came first for 20 of 20 sentences in English, 20 of 20 in Tamil and 19 of 20 mixed, and among the first five always. Questions of a computer's voice were understood in English in two of three cases, mixed in one of three, and in Tamil not at all: that voice is too unlike a person.

Tamil and Tanglish spoken by real people in everyday life, and the speed on a real phone, are not measured.

**Quantisation.** The offered files hold their numbers in 4 bits instead of 16 or 32, in blocks of 32 with a scale of their own, and calculate with 32 bits (`wi4b32_afp32` in the names of the Qwen files; the name of Gemma's file does not say how it was made). That makes a model about a quarter as large as with 16 bits and lets it fit a phone; the price is a little accuracy.

**Graphics chip or processor.** The app tries the phone's graphics chip first, as it writes faster and leaves the processor to the rest of the phone, and takes the processor when the chip cannot do it (`ai/Brain.kt`). All figures above were measured on a processor, as GitHub's computers have no graphics chip. How the two compare on a phone is not measured.

## Left out on purpose

- **Sealed sender.** It would hide the sender from the service, but needs a certificate service and more code. Named as a limit in the threat model.
- **A web or iPhone app.** The requirements ask for Android. The protocol documents make another client possible.
- **Analytics and crash reporting.** The app reports nothing about its use; the service only adds up sums for each day ([Decision 42](DECISIONS.md)). Errors are written to Android's own log without content.
