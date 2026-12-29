package com.noads.tv;

import android.content.Context;
import android.content.SharedPreferences;
import android.widget.Toast;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.IOException;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Sends diagnostic reports to the developer's log table. Can be turned off in the menu. */
final class LogUpload {
    private static final String TABLE =
            "https://yfinujwxfmaugwrhkdjk.supabase.co/rest/v1/noads_youtube_tv_log";
    /** Made to be public: it can only add rows to the table, not read or change them. */
    private static final String KEY = "sb_publishable_Camvvw9oyOJ7NnqwzwF9IQ_x6-PVavF";
    private static final int MAX_PER_RUN = 60;
    // Limits enforced by the table.
    private static final int MAX_DEVICE = 300;
    private static final int MAX_PAGE = 12000;
    private static final int MAX_LOG = 16000;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();

    private final Context app;
    private final SharedPreferences prefs;
    private int sent;

    LogUpload(Context context) {
        app = context.getApplicationContext();
        prefs = app.getSharedPreferences("log_upload", Context.MODE_PRIVATE);
    }

    boolean enabled() {
        return prefs.getBoolean("enabled", true);
    }

    void setEnabled(boolean on) {
        prefs.edit().putBoolean("enabled", on).apply();
        Toast.makeText(app, on ? R.string.upload_is_on : R.string.upload_is_off, Toast.LENGTH_LONG).show();
    }

    void announceOnce() {
        if (!enabled() || prefs.getBoolean("announced", false)) return;
        prefs.edit().putBoolean("announced", true).apply();
        Toast.makeText(app, R.string.upload_notice, Toast.LENGTH_LONG).show();
    }

    /** Sends one note from recorder.js, given as the JSON text WebView returns. */
    void sendNotes(String notes) {
        if (notes == null || "null".equals(notes)) return;
        try {
            JSONObject o = new JSONObject(notes);
            send(o.getString("kind"), o.getString("page"));
        } catch (JSONException e) {
            Diagnostics.log("bad notes: " + e.getMessage());
        }
    }

    void send(String kind, String page) {
        if (!enabled() || sent >= MAX_PER_RUN) return;
        sent++;
        WORKER.execute(() -> {
            try {
                post(new JSONObject()
                        .put("install_id", installId())
                        .put("version", Diagnostics.versionName(app))
                        .put("kind", kind)
                        .put("device", cut(Diagnostics.device(app), MAX_DEVICE))
                        .put("page", cut(clean(page), MAX_PAGE))
                        .put("log", cut(clean(Diagnostics.lines()), MAX_LOG)));
            } catch (IOException | JSONException e) {
                Diagnostics.log("log upload failed: " + e);
            }
        });
    }

    /** Console messages are written by YouTube, so anything that looks personal is dropped. */
    private static String clean(String text) {
        return text.replaceAll("[\\w.+-]+@[\\w-]+\\.\\w+", "[mail]")
                .replaceAll("(?i)(video_?id\\W{1,4}|\\bv=|youtu\\.be/)[\\w-]{11}", "$1[id]");
    }

    private static String cut(String text, int max) {
        return text.length() <= max ? text : text.substring(0, max);
    }

    /** A random number that tells one installation from another and nothing else. */
    private String installId() {
        String id = prefs.getString("id", null);
        if (id == null) {
            id = UUID.randomUUID().toString().replace("-", "").substring(0, 12);
            prefs.edit().putString("id", id).apply();
        }
        return id;
    }

    private static void post(JSONObject row) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(TABLE).openConnection();
        try {
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("apikey", KEY);
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("Prefer", "return=minimal");
            try (OutputStream out = c.getOutputStream()) {
                out.write(row.toString().getBytes("UTF-8"));
            }
            if (c.getResponseCode() != 201) throw new IOException("HTTP " + c.getResponseCode());
        } finally {
            c.disconnect();
        }
    }
}
