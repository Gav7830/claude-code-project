package com.noads.tv;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.SystemClock;
import android.speech.RecognizerIntent;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;

public class MainActivity extends Activity {
    private static final String HOME = "https://www.youtube.com/tv";
    /** YouTube serves its remote-friendly interface only to TV browsers. */
    private static final String TV_USER_AGENT =
            "Mozilla/5.0 (Web0S; Linux/SmartTV) AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/120.0.0.0 Safari/537.36 WebAppManager";

    private static final int MAX_QUICK_CRASHES = 3;
    private static final String PAGE_STATE = "(function(){var v=document.querySelector('video'),"
            + "n=window.__noads;return {adsRemoved:n?n.removed:'filter missing',adsSkipped:n&&n.skipped,"
            + "adsSeen:n&&n.adsSeen,installed:n&&n.installed,"
            + "video:v?{time:Math.round(v.currentTime),paused:v.paused,ready:v.readyState,"
            + "width:v.videoWidth,error:v.error&&v.error.code}:null,"
            + "adShowing:!!document.querySelector('.ad-showing')}})()";

    private FrameLayout root;
    private WebView web;
    private TextView offline;
    private String script;
    /** Crashes in a row where the page process died soon after it started. */
    private int quickCrashes;
    private long webCreatedAt;
    private final Updater updater = new Updater(this);
    private final VoiceGuide guide = new VoiceGuide(this);
    private long pausedAt;
    private boolean backArmed;
    private static final long AWAY_MS = 60_000;
    private static final long HOLD_FOR_VOICE_MS = 700;
    private static final long HOLD_FOR_MENU_MS = 3000;
    private Toast hint;
    private final Runnable voiceHint = () -> {
        hint = Toast.makeText(this, R.string.release_for_voice, Toast.LENGTH_LONG);
        hint.show();
    };
    private final Runnable holdMenu = () -> {
        disarmBack();
        showMenu();
    };
    private static final int VOICE_REQUEST = 1;
    /** What was said, until the page is running again and can search for it. */
    private String pendingSearch;
    private LogUpload upload;

    /** Collects what recorder.js noted, and notices an ad even when the scripts are missing. */
    private static final String TAKE_NOTES = "window.__noadsLog?__noadsLog.take():"
            + "document.querySelector('.ad-showing')?{kind:'ad',page:'scripts missing, ad showing'}:null";
    private static final long NOTES_EVERY_MS = 3000;
    private static final long START_REPORT_MS = 25_000;
    private final Runnable collectNotes = new Runnable() {
        @Override
        public void run() {
            web.evaluateJavascript(TAKE_NOTES, notes -> upload.sendNotes(notes));
            root.postDelayed(this, NOTES_EVERY_MS);
        }
    };
    private final Runnable startReport = () -> askPage(state -> upload.send("start", state));

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        if (!Device.isTv(this)) {
            startActivity(new Intent(this, MobileActivity.class));
            finish(); // Nothing below runs on a phone, so nothing is logged or sent from it.
            return;
        }
        Diagnostics.init(this);
        Diagnostics.log("WebView " + Diagnostics.webView(this));
        script = readAsset("adblock.js") + "\n" + readAsset("recorder.js");
        upload = new LogUpload(this);
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        offline = new TextView(this);
        offline.setTextColor(Color.WHITE);
        offline.setTextSize(24);
        offline.setGravity(Gravity.CENTER);
        offline.setBackgroundColor(Color.BLACK);
        offline.setVisibility(View.GONE);

        setContentView(root);
        createWebView();
        updater.check();
        root.postDelayed(startReport, START_REPORT_MS);
        upload.announceOnce();
        guide.showIfNeeded();
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void createWebView() {
        web = new WebView(this);
        webCreatedAt = SystemClock.elapsedRealtime();
        web.setBackgroundColor(Color.BLACK);
        root.removeAllViews();
        root.addView(web);
        root.addView(offline);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(TV_USER_AGENT);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true);

        boolean scriptAtDocumentStart = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT);
        Diagnostics.log("early filter " + (scriptAtDocumentStart ? "supported" : "not supported"));
        if (scriptAtDocumentStart) {
            WebViewCompat.addDocumentStartJavaScript(
                    web, script, Collections.singleton("https://*.youtube.com"));
        } else {
            Toast.makeText(this, R.string.old_webview, Toast.LENGTH_LONG).show();
        }

        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.loadUrl(HOME);
        web.requestFocus();
    }

    /**
     * Older WebViews cannot run the filter before the page, and a single early attempt can land in
     * the previous document. The script installs itself once, so repeating it is harmless.
     */
    private void inject(WebView view) {
        String url = view.getUrl();
        if (url != null && Hosts.under(Uri.parse(url).getHost(), "youtube.com")) {
            view.evaluateJavascript(script, null);
        }
    }

    private void showMessage(int text) {
        offline.setText(text);
        offline.setVisibility(View.VISIBLE);
    }

    private class Client extends WebViewClient {
        @Override
        public void onPageStarted(WebView view, String url, Bitmap icon) {
            Diagnostics.log("page started " + Diagnostics.safe(Uri.parse(url)));
            inject(view);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            Diagnostics.log("page finished " + Diagnostics.safe(Uri.parse(url)));
            inject(view);
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            inject(view);
        }

        @Override
        public void onReceivedHttpError(WebView view, WebResourceRequest request,
                                        WebResourceResponse response) {
            if (request.isForMainFrame() || response.getStatusCode() == 403) {
                Diagnostics.log("HTTP " + response.getStatusCode() + " "
                        + Diagnostics.safe(request.getUrl()));
            }
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            // Keep the app on YouTube and the Google sign-in pages.
            Uri uri = request.getUrl();
            return request.isForMainFrame()
                    && !("https".equals(uri.getScheme())
                    && (Hosts.under(uri.getHost(), "youtube.com")
                    || Hosts.under(uri.getHost(), "google.com")
                    || Hosts.under(uri.getHost(), "google.co.il")));
        }

        @Override
        public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            if (request.isForMainFrame() || !Hosts.isAd(uri.getHost(), uri.getPath())) return null;
            return new WebResourceResponse("text/plain", "utf-8", 204, "No Content",
                    Collections.singletonMap("Access-Control-Allow-Origin", "*"),
                    new ByteArrayInputStream(new byte[0]));
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
            if (request.isForMainFrame()) {
                Diagnostics.log("load failed: " + error.getDescription());
                showMessage(R.string.offline);
            }
        }

        @Override
        @TargetApi(26) // Older versions never call it.
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            Diagnostics.log("page process " + (detail.didCrash() ? "crashed" : "killed for memory"));
            // TVs are short on memory; restart the page instead of crashing the app.
            root.removeView(view);
            view.destroy();
            boolean quick = SystemClock.elapsedRealtime() - webCreatedAt < 60_000;
            quickCrashes = quick ? quickCrashes + 1 : 0;
            if (quickCrashes < MAX_QUICK_CRASHES) createWebView();
            else {
                showMessage(R.string.webview_crash);
                upload.send("start", "page keeps crashing");
            }
            return true;
        }
    }

    private class Chrome extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int progress) {
            inject(view);
        }

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            for (String r : request.getResources()) {
                if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(r)
                        && Hosts.under(request.getOrigin().getHost(), "youtube.com")) {
                    request.grant(new String[]{r});
                    return;
                }
            }
            request.deny();
        }

        @Override
        public boolean onConsoleMessage(ConsoleMessage m) {
            if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR) {
                Diagnostics.log("console: " + m.message().replaceAll("\\?\\S*", ""));
            }
            return true;
        }

        @Override
        public void onCloseWindow(WebView window) {
            finish(); // "Exit" in YouTube's own menu
        }

        @Override
        public Bitmap getDefaultVideoPoster() {
            // Hides the grey play icon WebView draws before a video starts.
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }
    }

    @Override
    public boolean dispatchKeyEvent(KeyEvent e) {
        int key = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;

        if (key == KeyEvent.KEYCODE_BACK) {
            handleBack(e, down);
            return true;
        }

        if (offline.getVisibility() == View.VISIBLE) {
            if (down && (key == KeyEvent.KEYCODE_DPAD_CENTER || key == KeyEvent.KEYCODE_ENTER)) {
                offline.setVisibility(View.GONE);
                if (quickCrashes >= MAX_QUICK_CRASHES) {
                    quickCrashes = 0;
                    createWebView();
                } else {
                    web.loadUrl(HOME);
                }
            }
            return true;
        }

        switch (key) {
            case KeyEvent.KEYCODE_DPAD_CENTER:
            case KeyEvent.KEYCODE_BUTTON_A:
                return forward(e, KeyEvent.KEYCODE_ENTER);
            case KeyEvent.KEYCODE_SEARCH: // Sent by some remotes; most keep it for the system.
                if (down && e.getRepeatCount() == 0) startVoiceSearch();
                return true;
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE:
                return media(down, 179);
            case KeyEvent.KEYCODE_MEDIA_PLAY:
                return media(down, 415);
            case KeyEvent.KEYCODE_MEDIA_PAUSE:
                return media(down, 19);
            case KeyEvent.KEYCODE_MEDIA_STOP:
                return media(down, 413);
            case KeyEvent.KEYCODE_MEDIA_REWIND:
                return media(down, 412);
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD:
                return media(down, 417);
            default:
                return super.dispatchKeyEvent(e);
        }
    }

    private void showMenu() {
        new AlertDialog.Builder(this)
                .setItems(new CharSequence[]{getString(R.string.menu_exit), getString(R.string.menu_log),
                                getString(upload.enabled() ? R.string.menu_upload_off : R.string.menu_upload_on)},
                        (d, which) -> {
                            if (which == 0) finish();
                            else if (which == 1) askPage(this::showReport);
                            else upload.setEnabled(!upload.enabled());
                        })
                .show();
    }

    /**
     * Listens with the TV's own speech recognition, so this app needs no microphone permission.
     * The remote's microphone button belongs to the system and opens the official YouTube app.
     */
    private void startVoiceSearch() {
        guide.hide();
        try {
            startActivityForResult(new Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                    .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                            RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH)
                    .putExtra(RecognizerIntent.EXTRA_PROMPT, getString(R.string.voice_prompt)), VOICE_REQUEST);
        } catch (ActivityNotFoundException | SecurityException e) {
            Diagnostics.log("voice search unavailable: " + e.getClass().getSimpleName());
            Toast.makeText(this, R.string.voice_unavailable, Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != VOICE_REQUEST) return;
        ArrayList<String> said = data == null ? null
                : data.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS);
        boolean heard = result == RESULT_OK && said != null && !said.isEmpty() && !said.get(0).trim().isEmpty();
        // The words themselves are private and stay out of the log.
        Diagnostics.log("voice search result " + result + (heard ? " with text" : " without text"));
        if (heard) {
            pendingSearch = said.get(0).trim();
            guide.learned();
        } else if (result != RESULT_CANCELED) {
            Toast.makeText(this, R.string.voice_not_heard, Toast.LENGTH_LONG).show();
        }
    }

    private void openPendingSearch() {
        if (pendingSearch == null) return;
        String page = "/search?q=" + Uri.encode(pendingSearch);
        pendingSearch = null;
        String url = web.getUrl();
        if (url != null && url.startsWith(HOME) && offline.getVisibility() != View.VISIBLE) {
            web.evaluateJavascript("location.hash=" + JSONObject.quote("#" + page), null);
        } else {
            offline.setVisibility(View.GONE);
            web.loadUrl(HOME + "#" + page);
        }
        web.requestFocus();
    }

    /** Asks the page for its state. A page that is stuck or crashed counts as "no answer". */
    private void askPage(ValueCallback<String> then) {
        boolean[] answered = {false};
        web.evaluateJavascript(PAGE_STATE, state -> {
            if (!answered[0]) then.onReceiveValue(state);
            answered[0] = true;
        });
        root.postDelayed(() -> {
            if (!answered[0]) then.onReceiveValue("no answer");
            answered[0] = true;
        }, 2000);
    }

    private void showReport(String state) {
        if (isFinishing() || isDestroyed()) return;
        upload.send("menu", state);
        TextView text = new TextView(this);
        text.setText(Diagnostics.report(this, state));
        text.setTextColor(Color.WHITE);
        text.setTextSize(12);
        text.setTextDirection(View.TEXT_DIRECTION_LTR);
        text.setPadding(32, 24, 32, 24);
        ScrollView scroll = new ScrollView(this);
        scroll.setFocusable(true);
        scroll.addView(text);
        AlertDialog dialog = new AlertDialog.Builder(
                this, android.R.style.Theme_Material_NoActionBar_Fullscreen).setView(scroll).create();
        dialog.show();
        scroll.requestFocus();
    }

    /**
     * Short press: back. Held for about a second and released: voice search. Held for three
     * seconds: the menu, even if the page is stuck. Only the release tells the first two apart.
     */
    private void handleBack(KeyEvent e, boolean down) {
        if (down) {
            if (e.getRepeatCount() > 0) return;
            backArmed = true;
            root.postDelayed(voiceHint, HOLD_FOR_VOICE_MS);
            root.postDelayed(holdMenu, HOLD_FOR_MENU_MS);
            return;
        }
        if (!backArmed) return;
        disarmBack();
        if (e.isCanceled()) return;
        if (e.getEventTime() - e.getDownTime() >= HOLD_FOR_VOICE_MS) {
            startVoiceSearch();
        } else if (offline.getVisibility() == View.VISIBLE) {
            finish();
        } else {
            forward(KeyEvent.changeAction(e, KeyEvent.ACTION_DOWN), KeyEvent.KEYCODE_ESCAPE);
            forward(e, KeyEvent.KEYCODE_ESCAPE);
        }
    }

    private void disarmBack() {
        backArmed = false;
        root.removeCallbacks(voiceHint);
        root.removeCallbacks(holdMenu);
        if (hint != null) hint.cancel();
        hint = null;
    }

    private boolean forward(KeyEvent e, int key) {
        web.dispatchKeyEvent(new KeyEvent(e.getDownTime(), e.getEventTime(), e.getAction(), key,
                e.getRepeatCount(), e.getMetaState(), e.getDeviceId(), 0, e.getFlags(), e.getSource()));
        return true;
    }

    private boolean media(boolean down, int code) {
        if (down) web.evaluateJavascript("window.__noadsKey&&__noadsKey(" + code + ")", null);
        return true;
    }

    @Override
    protected void onPause() {
        pausedAt = SystemClock.elapsedRealtime();
        disarmBack();
        web.evaluateJavascript(
                "document.querySelectorAll('video').forEach(function(v){v.pause()})", null);
        web.onPause();
        root.removeCallbacks(collectNotes);
        CookieManager.getInstance().flush(); // keeps the user signed in
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        root.removeCallbacks(collectNotes);
        root.postDelayed(collectNotes, NOTES_EVERY_MS);
        openPendingSearch();
        // Not after a short break such as voice search, where an update would interrupt.
        if (pausedAt != 0 && SystemClock.elapsedRealtime() - pausedAt > AWAY_MS) updater.check();
    }

    @Override
    protected void onDestroy() {
        if (web != null) {
            root.removeCallbacks(startReport);
            root.removeAllViews();
            web.destroy();
        }
        super.onDestroy();
    }

    private String readAsset(String name) {
        try (InputStream in = getAssets().open(name)) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            for (int n; (n = in.read(buf)) > 0; ) out.write(buf, 0, n);
            return out.toString("UTF-8");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }
}
