# claude-code-project

## NoAds TV

An Android TV app (Android 6 and later) that opens YouTube's TV interface and removes ads from it.

- `app/src/main/assets/adblock.js` strips ad data from YouTube's responses.
- `app/src/main/java/com/noads/tv/` holds the app: WebView, remote-control keys, ad-server blocking.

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
