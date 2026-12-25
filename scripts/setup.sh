#!/bin/sh
# Prepares a computer for work on this project, tests everything and builds a debug app.
# scripts/setup.sh quick: without the tests of the app, which take about an hour on one computer.
set -eu
cd "$(dirname "$0")/.."
bad=0
need() { command -v "$1" >/dev/null 2>&1 || { echo "Missing: $2"; bad=1; }; }
need node "Node 22 or newer, https://nodejs.org"
need java "JDK 21, https://adoptium.net"
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-$(sed -n 's/^sdk.dir=//p' android/local.properties 2>/dev/null || true)}}
[ -n "$SDK" ] && [ -d "$SDK" ] || { echo "Missing: Android command line tools, https://developer.android.com/studio#command-tools (then set ANDROID_HOME)"; bad=1; }
[ $bad = 0 ] || exit 1
for p in "platforms;android-37.1" "build-tools;36.1.0" "ndk;29.0.14206865"; do
    d=$(echo "$p" | tr ';' '/'); [ -d "$SDK/$d" ] || "$SDK/cmdline-tools/latest/bin/sdkmanager" "$p"
done
[ -f android/local.properties ] || echo "sdk.dir=$SDK" > android/local.properties
(cd cloud && npm ci && npm run check && npm test)
if [ "${1:-}" = quick ]; then (cd android && ./gradlew :app:assembleDebug)
else (cd android && ./gradlew :core:testDebugUnitTest :app:testDebugUnitTest :app:assembleDebug); fi
echo
echo "Ready. The app: android/app/build/outputs/apk/debug. The service on this computer: cd cloud && node dev-server.mjs serve --data DIR"
