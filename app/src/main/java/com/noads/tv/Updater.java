package com.noads.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.os.SystemClock;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Installs the version published in the repository's dist folder when it is newer than this one.
 * Android itself refuses an update that is not signed with the same key. The phone app uses this too.
 */
class Updater {
    private static final String DIST =
            "https://raw.githubusercontent.com/Gav7830/claude-code-project/main/dist/";

    private static final long CHECK_EVERY_MS = 10 * 60_000;
    private static final long RETRY_EVERY_MS = 60 * 60_000;
    private static long checkedAt;
    private static long triedAt;
    private static String tried;

    private final Activity activity;
    private final String versionFile;
    private final String apkFile;
    private final long checkEveryMs;

    Updater(Activity activity) {
        this(activity, "version.json", "GClaudeTube.apk", CHECK_EVERY_MS);
    }

    Updater(Activity activity, String versionFile, String apkFile, long checkEveryMs) {
        this.activity = activity;
        this.versionFile = versionFile;
        this.apkFile = apkFile;
        this.checkEveryMs = checkEveryMs;
    }

    /** Installing closes the app. Asked right before the update starts. */
    boolean mayInterrupt() {
        return true;
    }

    /** Called whenever the app comes to the front. Runs on the main thread. */
    void check() {
        long now = SystemClock.elapsedRealtime();
        if (checkedAt != 0 && now - checkedAt < checkEveryMs) return;
        checkedAt = now;
        new Thread(() -> {
            try {
                String latest = new JSONObject(readText(DIST + versionFile)).getString("version");
                String installed = activity.getPackageManager()
                        .getPackageInfo(activity.getPackageName(), 0).versionName;
                if (Version.isNewer(latest, installed)) onUi(() -> start(latest));
            } catch (Exception e) {
                Diagnostics.log("update check failed: " + e); // Never disturb viewing over this.
            }
        }).start();
    }

    /** Declining Android's confirmation returns here, so one version is not tried over and over. */
    private void start(String version) {
        if (!mayInterrupt()) return;
        long now = SystemClock.elapsedRealtime();
        if (version.equals(tried) && now - triedAt < RETRY_EVERY_MS) return;
        tried = version;
        triedAt = now;
        install(version);
    }

    private void install(String version) {
        AlertDialog progress = new AlertDialog.Builder(activity)
                .setMessage(activity.getString(R.string.update_progress, version))
                .setCancelable(false)
                .show();
        Context app = activity.getApplicationContext();
        new Thread(() -> {
            try {
                stage(app, DIST + apkFile + "?v=" + version);
            } catch (Exception e) {
                Diagnostics.log("update failed: " + e);
                onUi(() -> Toast.makeText(app, R.string.update_failed, Toast.LENGTH_LONG).show());
            }
            onUi(progress::dismiss);
        }).start();
    }

    private static void stage(Context app, String url) throws IOException {
        PackageInstaller installer = app.getPackageManager().getPackageInstaller();
        PackageInstaller.SessionParams params =
                new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
        params.setAppPackageName(app.getPackageName());
        if (Build.VERSION.SDK_INT >= 31) {
            // After the first in-app update, Android 12+ can skip its own confirmation.
            params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED);
        }
        int id = installer.createSession(params);
        try (PackageInstaller.Session session = installer.openSession(id)) {
            HttpURLConnection c = open(url);
            try (InputStream in = c.getInputStream();
                 OutputStream out = session.openWrite("GClaudeTube.apk", 0, -1)) {
                long size = copy(in, out);
                long expected = c.getContentLength();
                if (expected >= 0 && size != expected) throw new IOException("download cut off");
                session.fsync(out);
            } finally {
                c.disconnect();
            }
            // The installer adds the result to this intent, so it has to be mutable.
            int flags = PendingIntent.FLAG_UPDATE_CURRENT
                    | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);
            session.commit(PendingIntent.getBroadcast(app, id,
                    new Intent(app, InstallReceiver.class), flags).getIntentSender());
        } catch (IOException | RuntimeException e) {
            try {
                installer.abandonSession(id);
            } catch (RuntimeException ignored) {
                // Already gone.
            }
            throw e;
        }
    }

    private void onUi(Runnable r) {
        activity.runOnUiThread(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) r.run();
        });
    }

    private static HttpURLConnection open(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "GClaudeTube");
        if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
        return c;
    }

    private static String readText(String url) throws IOException {
        HttpURLConnection c = open(url);
        try (InputStream in = c.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            copy(in, out);
            return out.toString("UTF-8");
        } finally {
            c.disconnect();
        }
    }

    private static long copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[16384];
        long total = 0;
        for (int n; (n = in.read(buf)) != -1; total += n) out.write(buf, 0, n);
        return total;
    }
}
