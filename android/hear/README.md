# The engine that understands speech

`android/app/src/main/jniLibs/*/libears.so` is [tinyASR](https://github.com/dkaraush/tinyasr) (Apache-2.0) at the state `c2e03f26442ab2e4b9e14c3919a85eede2f86d84`, with the small door `ears.c` in front of it (`app.relay.ai.TinyEars`). It is built apart from the app, so that building the app needs no Rust.

| File | SHA-256 |
|---|---|
| `arm64-v8a/libears.so` | `95a4637631994962343841cfc4aaf90547606a63ec60884dea659dbc90c5801a` |
| `x86_64/libears.so` | `9bd5148a3bacbe8016669287141671d1dc0ca763d2b5f135a7a055b1a3f47392` |

Made on 31 December 2026 by the workflow Hear with rustc 1.100.1 and the Android NDK 29. To make them anew, on Linux, with `ANDROID_HOME` set:

```
sh android/hear/build.sh
```

The language packs are not in the app. Their addresses and fingerprints are in `ai/TinyEars.kt`; they come from the same state of the project, only after a person has said yes.

## How well it hears

`.github/workflows/hear.yml`, started by hand, builds the engine for the computer at GitHub and measures it with `measure/measure.py`: recordings of FLEURS (Google, CC BY 4.0) in English and Tamil, the same with noise and packed as small as a voice message, a recording of many minutes, silence, noise and tunes, and English words set into Tamil sentences. `HeardForRealTest` then goes the whole way in the app's own code: sound, recogniser, question, what is found in the chats. The recordings are fetched there and are not part of the app. The figures stand in `docs/TECHNOLOGY_SELECTION.md`.
