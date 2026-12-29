package com.noads.tv;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.util.Log;

import androidx.webkit.WebViewCompat;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/**
 * A short log for troubleshooting. {@link LogUpload} sends it unless that is turned off.
 * Addresses are stored without their query, which can hold sign-in codes.
 */
final class Diagnostics {
    private static final int MAX_LINES = 60;
    private static final ArrayDeque<String> LINES = new ArrayDeque<>();
    private static File file;

    private Diagnostics() {}

    static synchronized void init(Context context) {
        if (file != null) return;
        file = new File(context.getFilesDir(), "diagnostics.log");
        try (InputStream in = new FileInputStream(file)) {
            byte[] data = new byte[(int) file.length()];
            int n = in.read(data);
            if (n > 0) for (String line : new String(data, 0, n, "UTF-8").split("\n")) add(line);
        } catch (IOException e) {
            // First run: nothing saved yet.
        }
        Thread.UncaughtExceptionHandler next = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
            StackTraceElement[] at = error.getStackTrace();
            log("APP CRASH " + error + (at.length > 0 ? " at " + at[0] : ""));
            if (next != null) next.uncaughtException(thread, error);
        });
        log("--- start");
    }

    static synchronized void log(String message) {
        Log.i("NoAds", message);
        String text = message.replace('\n', ' ');
        if (text.length() > 200) text = text.substring(0, 200);
        add(new SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(new Date()) + " " + text);
        if (file == null) return;
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(String.join("\n", LINES).getBytes("UTF-8"));
        } catch (IOException e) {
            Log.w("NoAds", "cannot save log", e);
        }
    }

    private static void add(String line) {
        LINES.addLast(line);
        while (LINES.size() > MAX_LINES) LINES.removeFirst();
    }

    /** Newest first, so the useful part fits in one photo of the screen. */
    static String report(Context context, String page) {
        return context.getString(R.string.app_name) + " " + versionName(context) + " | " + device(context)
                + "\npage " + page + "\n\n" + lines();
    }

    static String device(Context context) {
        return Build.MANUFACTURER + " " + Build.MODEL + " | Android " + Build.VERSION.RELEASE
                + "\nWebView " + webView(context);
    }

    static synchronized String lines() {
        StringBuilder out = new StringBuilder();
        for (java.util.Iterator<String> i = LINES.descendingIterator(); i.hasNext(); ) {
            out.append(i.next()).append('\n');
        }
        return out.toString();
    }

    static String webView(Context context) {
        PackageInfo p = WebViewCompat.getCurrentWebViewPackage(context);
        return p == null ? "missing" : p.packageName + " " + p.versionName;
    }

    static String safe(Uri uri) {
        return uri == null ? "?" : uri.getHost() + uri.getPath();
    }

    static String versionName(Context context) {
        try {
            return context.getPackageManager().getPackageInfo(context.getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "?";
        }
    }
}
