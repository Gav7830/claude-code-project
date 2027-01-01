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
./gradlew assembleRelease lintTvRelease lintPhoneRelease --parallel --console=plain
check() { # file, activity of the icon
    local info
    info=$("$(ls -d "$ANDROID_HOME"/build-tools/* | tail -1)/aapt2" dump badging "$1")
    for line in "^launchable-activity: name='com.noads.tv.$2'" "^leanback-launchable-activity: name='com.noads.tv.$2'" \
        "^  *uses-feature-not-required: name='android.hardware.touchscreen'"; do
        grep -q "$line" <<<"$info" || { echo "$1: missing $line" >&2; exit 1; }
    done
}
check app/build/outputs/apk/tv/release/app-tv-release.apk MainActivity
check app/build/outputs/apk/phone/release/app-phone-release.apk MobileActivity
version=$(sed -n 's/.*versionName "\(.*\)".*/\1/p' app/build.gradle)
mkdir -p dist
cp app/build/outputs/apk/tv/release/app-tv-release.apk dist/GClaudeTube.apk
cp app/build/outputs/apk/phone/release/app-phone-release.apk dist/GClaudeTube-Mobile.apk
printf '{"version": "%s"}\n' "$version" > dist/version.json
cp dist/version.json dist/mobile-version.json # phone versions up to 1.7 look here
echo "dist/ is ready: version $version"
