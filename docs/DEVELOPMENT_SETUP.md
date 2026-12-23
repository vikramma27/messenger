# Development setup

## One command

| | |
|---|---|
| Windows | `powershell -ExecutionPolicy Bypass -File scripts\setup.ps1` |
| Linux, macOS | `sh scripts/setup.sh` |

It checks for Go 1.27+, JDK 21 and the Android SDK, says exactly what is missing and how to get it, fetches the SDK packages, builds the test server, runs all tests and builds a debug APK.

## By hand

```sh
sh scripts/server.sh test                                   # the server the app's tests talk to
(cd server && go test ./...)
(cd android && ./gradlew :core:testDebugUnitTest)           # engine
(cd android && ./gradlew :app:testDebugUnitTest)            # screens, calls, vault, assistant
(cd android && ./gradlew :app:assembleDebug)                # app/build/outputs/apk/debug
sh scripts/server.sh                                        # dist/relay-…
python scripts/site.py --repo owner/name                    # dist/site
```

On a small computer: `./gradlew … --max-workers=1 -Dorg.gradle.jvmargs="-Xmx1536m -XX:MaxMetaspaceSize=700m" -Pkotlin.compiler.execution.strategy=in-process`.

## Trying it with an emulator

1. `cd server && go run .` prints an invitation. For the emulator set `"publicHost": "10.0.2.2:8443"` in `relay-data/config.json` first.
2. Install the `x86_64` APK.
3. "Join with an invitation" › "Paste the link".

Two emulators, or an emulator and a phone, make a conversation. Set the camera of the emulator to "virtual scene" for video calls.

## Where things are

```
android/core      engine, encryption, database, network, vault, backup, and their tests
android/app       screens (ui), calls, games, assistant (ai), background work (work)
server            the relay
site              website
deploy            installers, Docker
scripts           setup, builds, licence list, sounds
docs              this folder
brand.properties  product name, application id, link scheme, version
```

## Rules of the code

- Everything that changes state goes through `engine.tx { }`. No screen writes to the database directly.
- No plain contents, names or keys in logs or exceptions.
- No personal names in code, tests, samples or pictures: Local User, Contact, Host, Guest.
- A new dependency needs a reason in [DECISIONS.md](DECISIONS.md), a free licence that fits AGPL-3.0, and a run of `scripts/licences.py`.
- Texts are short and say what to do.

## Release

1. Set `version` and `code` in `brand.properties` and add a chapter to [CHANGELOG.md](CHANGELOG.md).
2. `git tag v1.2.0 && git push --tags`. The build tests everything and makes the release.

Signing: the secrets `SIGN_KEYSTORE` (base64), `SIGN_PASSWORD` and `SIGN_ALIAS` in the repository, or `android/keystore.properties` with `file`, `password`, `alias` on a PC. Neither is ever committed.
