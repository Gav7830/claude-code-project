#!/usr/bin/env bash
# Builds the signed app and places it in dist/, where users and the in-app updater fetch it.
set -euo pipefail
cd "$(dirname "$0")"
[ -f keystore.properties ] || { echo "keystore.properties is missing; updates must be signed (see README.md)" >&2; exit 1; }
node test/adblock.test.js
node test/recorder.test.js
node test/playback.test.js
classes=$(mktemp -d)
trap 'rm -rf "$classes"' EXIT
javac -d "$classes" app/src/main/java/com/noads/tv/Version.java test/VersionTest.java
java -cp "$classes" com.noads.tv.VersionTest
./gradlew assembleRelease lintRelease --parallel --console=plain
version=$(sed -n 's/.*versionName "\(.*\)".*/\1/p' app/build.gradle)
mkdir -p dist
cp app/build/outputs/apk/release/app-release.apk dist/GClaudeTube.apk
cp mobile/build/outputs/apk/release/mobile-release.apk dist/GClaudeTube-Mobile.apk
printf '{"version": "%s"}\n' "$version" > dist/version.json
mobile=$(sed -n 's/.*versionName "\(.*\)".*/\1/p' mobile/build.gradle)
printf '{"version": "%s"}\n' "$mobile" > dist/mobile-version.json
echo "dist/ is ready: version $version, phone app $mobile"
