package com.noads.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.util.Log;
import android.widget.Toast;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Offers the newest GitHub release when it is newer than the installed app.
 * Android itself refuses an update that is not signed with the same key.
 */
final class Updater {
    private static final String REPO = "Gav7830/claude-code-project";
    private static final String LATEST = "https://api.github.com/repos/" + REPO + "/releases/latest";
    private static final String TAG = "NoAds";

    private final Activity activity;

    Updater(Activity activity) {
        this.activity = activity;
    }

    void check() {
        new Thread(() -> {
            try {
                String tag = new JSONObject(readText(LATEST)).getString("tag_name");
                String installed = activity.getPackageManager()
                        .getPackageInfo(activity.getPackageName(), 0).versionName;
                if (Version.isNewer(tag, installed)) onUi(() -> offer(tag));
            } catch (Exception e) {
                Log.w(TAG, "update check failed", e); // Never disturb viewing over this.
            }
        }).start();
    }

    private void offer(String tag) {
        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(R.string.update_title)
                .setMessage(activity.getString(R.string.update_message, tag.replace("v", "")))
                .setPositiveButton(R.string.update_now, (d, w) -> install(tag))
                .setNegativeButton(R.string.update_later, null)
                .create();
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).requestFocus();
    }

    private void install(String tag) {
        AlertDialog progress = new AlertDialog.Builder(activity)
                .setMessage(R.string.update_progress)
                .setCancelable(false)
                .show();
        Context app = activity.getApplicationContext();
        new Thread(() -> {
            try {
                stage(app, "https://github.com/" + REPO + "/releases/download/" + tag + "/NoAdsTV.apk");
            } catch (Exception e) {
                Log.w(TAG, "update failed", e);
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
                 OutputStream out = session.openWrite("NoAdsTV.apk", 0, -1)) {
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
        c.setRequestProperty("User-Agent", "NoAdsTV");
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
