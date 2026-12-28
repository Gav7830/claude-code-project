# claude-code-project

## NoAds TV

An Android TV app (Android 6 and later) that opens YouTube's TV interface and removes ads from it.

**[Download NoAdsTV.apk](https://github.com/Gav7830/claude-code-project/releases/latest/download/NoAdsTV.apk)** (always the newest version)

From version 1.1 the app checks for a new release when it starts and offers to install it.

- `app/src/main/assets/adblock.js` strips ad data from YouTube's responses.
- `app/src/main/java/com/noads/tv/` holds the app: WebView, remote-control keys, ad-server blocking, updates.

Build (needs the Android SDK and JDK 17 or later): `./gradlew assembleRelease`

Test the filter (needs Playwright with Chromium): `node test/adblock.test.js`

### Signing

The signing key is not in this repository. To get a signed APK, put the key file in the
project root and create `keystore.properties` next to it:

```
storeFile=noads.jks
storePassword=...
keyAlias=noads
keyPassword=...
```

Without that file the build produces an unsigned APK.

### Releasing a version

1. Raise `versionCode` and `versionName` in `app/build.gradle`, build, and push.
2. Publish a GitHub release tagged `v<versionName>` with the signed APK attached as `NoAdsTV.apk`.

The tag and the file name must match exactly, because the in-app updater looks for them.
