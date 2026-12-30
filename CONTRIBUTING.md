# Working on it

## Build and test

| | |
|---|---|
| Windows | `powershell -ExecutionPolicy Bypass -File scripts\setup.ps1` |
| Linux, macOS | `sh scripts/setup.sh` |

It needs Node 22 or newer, JDK 21 and the Android SDK. Single parts, faster: [DEVELOPMENT_SETUP](docs/DEVELOPMENT_SETUP.md). GitHub runs the same on every push to `main` (`.github/workflows/build.yml`).

Before a commit, in a second:

```
python scripts/checks/all.py
```

These checks hold the rules of the project: no name of a real person, no other brand, no window of Android's own, no part that costs money, no sentence about encryption that nobody has checked.

## How a change is made

1. A fault first gets a test that fails because of it. Then comes the repair.
2. Every rare case that is handled gets a line in [EDGES-REVIEW](docs/audits/EDGES-REVIEW.md) with the test that proves it.
3. What a person notices gets a sentence in the [changelog](docs/CHANGELOG.md), in plain words.
4. The service must go on working with older apps: only additions. The phone's database gets a new version and a migration for each change.
5. What only Android itself can show is played on an emulator by the scripts in `scripts/device`.

## Where things are

`android/core` knows nothing of screens, `android/app` nothing of how the service is spoken to, `cloud` nothing of what is in a message. See [ARCHITECTURE](docs/ARCHITECTURE.md).

## Licence

What you add stands under [AGPL-3.0](LICENSE), like the rest.
