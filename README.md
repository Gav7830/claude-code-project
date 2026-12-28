# claude-code-project

## NoAds TV

An Android TV app (Android 6 and later) that opens YouTube's TV interface and removes ads from it.

**[Download NoAdsTV.apk](https://github.com/Gav7830/claude-code-project/raw/main/dist/NoAdsTV.apk)** (always the newest version)

From version 1.1 the app checks for a new version when it starts and offers to install it.

- `app/src/main/assets/adblock.js` strips ad data from YouTube's responses.
- `app/src/main/java/com/noads/tv/` holds the app: WebView, remote-control keys, ad-server blocking, updates.

Build (needs the Android SDK and JDK 17 or later): `./gradlew assembleRelease`

Test the filter (needs Playwright with Chromium): `node test/adblock.test.js`

### Troubleshooting

Hold Back on the remote and choose the diagnostic log. The log stays on the device and leaves out
address parameters, which can hold sign-in codes.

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

### Publishing a version

1. Raise `versionCode` and `versionName` in `app/build.gradle`.
2. Run `./publish.sh`. It builds and tests the app, then updates `dist/`.
3. Commit and push. Installed apps offer the update the next time they start.
