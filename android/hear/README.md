# The engine for spoken answers

`android/app/src/main/jniLibs/*/libears.so` is [tinyASR](https://github.com/dkaraush/tinyasr) (Apache-2.0) at the state `c2e03f26442ab2e4b9e14c3919a85eede2f86d84`, with the small door `ears.c` in front of it (`app.relay.ai.TinyEars`). It is built apart from the app, so that building the app needs no Rust.

| File | SHA-256 |
|---|---|
| `arm64-v8a/libears.so` | `4b6e7f25449ffa7e9e1f0d7626e554f36bd7040cabfbd8617f9fc386b8eea52c` |
| `x86_64/libears.so` | `da40483f229fa61f13c2c442829d2dfdf09ede746730cfc759fa547c8dc0f0ba` |

Made on 30 December 2026 with rustc 1.100.1 and the Android NDK 29. To make them anew, on Linux, with `ANDROID_HOME` set:

```
sh android/hear/build.sh
```

The language packs are not in the app. Their addresses and fingerprints are in `ai/TinyEars.kt`; they come from the same state of the project, only after a person has said yes.
