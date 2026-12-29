#!/usr/bin/env bash
# Local/private Android build. No publication or deployment.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_HOME:?Set ANDROID_HOME to an installed Android SDK 35}"
mkdir -p verification
./gradlew --no-daemon assembleDebug testDebugUnitTest lintDebug 2>&1 | tee verification/android-build.log
apk=app/build/outputs/apk/debug/app-debug.apk
test -s "$apk"
"$ANDROID_HOME/build-tools/35.0.0/apksigner" verify --verbose --print-certs "$apk" | tee verification/apk-signing.log
sha256sum "$apk" | tee verification/apk.sha256
