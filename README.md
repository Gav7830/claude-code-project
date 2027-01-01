# claude-code-project

## GClaudeTube

Called NoAds TV until version 1.5. The package is still `com.noads.tv`, because Android needs it to
update installed apps. Versions up to 1.6 look for updates under the old file name, which is gone, so
they have to be updated once from the link below.

An Android TV app (Android 6 and later) that opens YouTube's TV interface and removes ads from it.

**[Download GClaudeTube.apk](https://github.com/Gav7830/claude-code-project/raw/main/dist/GClaudeTube.apk)** (always the newest version)

From version 1.1 the app checks for a new version when it starts and offers to install it.

- `app/src/main/assets/adblock.js` strips ad data from YouTube's responses.
- `app/src/main/assets/recorder.js` notes how ads behaved, for the diagnostic log.
- `app/src/main/java/com/noads/tv/` holds the app: WebView, remote-control keys, ad-server blocking, updates.

Build (needs the Android SDK and JDK 17 or later): `./gradlew assembleRelease`

Test the filter (needs Playwright with Chromium): `node test/adblock.test.js`, `node test/recorder.test.js` and `node test/playback.test.js`

### Voice search

Hold Back for about a second and release it. The results open inside the app, without ads. The remote's own
microphone button belongs to the TV and opens the official YouTube app instead. The app explains this on
screen when it opens, until voice search was used once or the explanation was shown five times.

### Phone app

**[Download GClaudeTube-Mobile.apk](https://github.com/Gav7830/claude-code-project/raw/main/dist/GClaudeTube-Mobile.apk)**

`mobile/` is a separate app for phones: YouTube's mobile site with the same ad filter. It looks
for a new version every time it is opened and installs it, unless something is playing. It does not send logs.
On a TV it only shows where to get the TV app.

A video with sound goes on playing when the screen is off or another app is in front. A notification has a
pause button, which also works from the lock screen and headphones. It stays, also while paused, until the app is swiped
away. The app can use the internet, run a playback service and keep the phone awake while it plays.
It asks to show notifications when first opened, and to use the microphone when voice search is first tapped.

### Troubleshooting

Hold Back on the remote for three seconds and choose the diagnostic log. It leaves out address parameters, which can
hold sign-in codes.

From version 1.5 the app also sends this log to the developer when it starts, when an ad gets
through, for a sample of videos, and when the log is opened. Each report has the app, Android and
WebView versions, the TV model, a random installation number, errors, and technical details about
the player and the ad. It has no account details, searches, video titles or video ids. Reports older
than 14 days are deleted when a new one arrives. To turn sending off, hold Back for three seconds and choose
"כיבוי שליחת יומן אוטומטית".

`LogUpload.java` holds a publishable key that can only add rows to the `gclaudetube_log` table, not read them.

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
3. Commit and push. Installed apps update themselves the next time they are opened.
