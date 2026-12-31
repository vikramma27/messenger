# Development setup

## One command

| | |
|---|---|
| Windows | `powershell -ExecutionPolicy Bypass -File scripts\setup.ps1` |
| Linux, macOS | `sh scripts/setup.sh` |

It checks for Node 22 or newer, JDK 21 and the Android SDK, says exactly what is missing and how to get it, fetches the SDK packages, runs the service's checks and tests (`npm ci`, `npm run check`, `npm test` in `cloud/`), runs the engine and app tests and builds a debug APK. No Go is needed.

## By hand

```sh
(cd cloud && npm ci && npm run check && npm test)          # the service, <!--n:service-->468<!--/n--> tests
(cd android && ./gradlew :core:testDebugUnitTest)           # engine, against the real service
(cd android && ./gradlew :app:testDebugUnitTest)            # screens, calls, vault, assistant
(cd android && ./gradlew :app:assembleDebug)                # app/build/outputs/apk/debug
python scripts/site.py --repo owner/name                    # dist/site
```

The Android tests start the real service on this computer through `cloud/dev-server.mjs` (Miniflare/workerd), so `npm ci` in `cloud/` must have run once.

On a small computer: `./gradlew … --max-workers=1 -Dorg.gradle.jvmargs="-Xmx1536m -XX:MaxMetaspaceSize=700m" -Pkotlin.compiler.execution.strategy=in-process`.

## Trying it with an emulator

1. `cd cloud && node dev-server.mjs serve --data DIR` runs the service on this computer. Put `{"listen": ":8443"}` (and `"powDifficulty"` if you want the proof of work) in `DIR/config.json`; the service has a self-signed certificate.
2. Build the app for it: `./gradlew :app:assembleDebug -Pserver=10.0.2.2:8443 -PserverPin=<key>` (the key pin is printed by `node dev-server.mjs invite --data DIR`). Without these the app talks to the address in `brand.properties`.
3. Install the `x86_64` APK and tap **Begin**.

Two emulators, or an emulator and a phone, make a conversation. Friend invitations work between them. Set the camera of the emulator to "virtual scene" for video calls.

## Where things are

```
android/core      engine, encryption, database, network, vault, backup, and their tests
android/app       screens (ui), calls, games, assistant (ai), background work (work)
android/hear      the engine for spoken answers (tinyASR), built apart from the app
android/minds     asks the language models the same questions on a computer, to compare them
cloud             the service (TypeScript, Cloudflare Workers), tests, dev-server.mjs, deploy.mjs
site              website
scripts           setup, icons, sounds, design tokens, licence list
.github/workflows build.yml (tests, build, release, try-outs), rules.yml (checks), service.yml (tests, deploy), repro.yml (same build twice, empty computer), backup.yml (locked backup of the service)
docs              this folder
brand.properties  product name, application id, link scheme, version, service address
```

## Rules of the code

- Everything that changes state goes through `engine.tx { }`. No screen writes to the database directly.
- No plain contents, names or keys in logs or exceptions.
- No personal names in code, tests, samples or pictures: Local User, Contact, Maintainer, Guest.
- A new dependency needs a reason in [DECISIONS.md](DECISIONS.md), a free licence that fits AGPL-3.0, and a run of `scripts/licences.py`.
- Texts are short and say what to do.

## Deploying the service

`cd cloud && CLOUDFLARE_API_TOKEN=... npm run deploy`, or the workflow `service.yml` (push to `main` touching `cloud/`, or by hand). Steps and secrets: [DEPLOYMENT_GUIDE](DEPLOYMENT_GUIDE.md). The service has run at its address since 24 December 2026; a push to `main` updates it.

## Release

1. Set `version` and `code` in `brand.properties` and add a chapter to [CHANGELOG.md](CHANGELOG.md).
2. Push to `main`: `build.yml` tests everything and builds the APK. When all is green, make a release with that APK (`gh release create`), under the file name that `download=` in `brand.properties` ends with, also in the repository that this address names.

Signing: the secrets `SIGN_KEYSTORE` (base64), `SIGN_PASSWORD` and `SIGN_ALIAS` in the repository, or `android/keystore.properties` with `file`, `password`, `alias` on a PC. Neither is ever committed.
