package com.noads.tv;

import android.Manifest;
import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebSettings;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;

/**
 * YouTube's mobile site with the ad filter, for phones. While {@link PlaybackService} runs, the page
 * goes on playing with the screen off or another app in front.
 */
public class MobileActivity extends Activity implements PlaybackService.Player {
    private static final String HOME = "https://m.youtube.com/";
    private static final String TV_APP = "com.noads.tv";
    private static final int ASK_MIC = 1;
    private static final int ASK_NOTIFICATIONS = 2;

    /** Looks for a new version at every opening, but never cuts off a song that is playing. */
    private final Updater updater = new Updater(this, "mobile-version.json", "GClaudeTube-Mobile.apk", 0) {
        @Override
        boolean mayInterrupt() {
            return !PlaybackService.isPlaying();
        }
    };
    private FrameLayout root;
    private WebView web;
    private TextView offline;
    private String script;
    private String playbackScript;
    private String micScript;
    private boolean started;
    private PermissionRequest micRequest; // waiting for the user to answer Android's question
    private View fullscreen;
    private WebChromeClient.CustomViewCallback fullscreenDone;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        script = readAsset("adblock.js");
        playbackScript = readAsset("playback.js");
        micScript = readAsset("mic.js");
        root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        // Android 15 draws apps under the system bars; full-screen video should still use it all.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (fullscreen != null) v.setPadding(0, 0, 0, 0);
            else v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            return insets.consumeSystemWindowInsets();
        });

        offline = new TextView(this);
        offline.setText(R.string.offline);
        offline.setTextColor(Color.WHITE);
        offline.setTextSize(20);
        offline.setGravity(Gravity.CENTER);
        offline.setBackgroundColor(Color.BLACK);
        offline.setVisibility(View.GONE);
        offline.setOnClickListener(v -> {
            v.setVisibility(View.GONE);
            web.reload();
        });

        setContentView(root);
        createWebView(HOME);
        askForNotifications();
        offerToRemoveTvApp();
    }

    /** The TV app has the same name and icon. Android asks the user again before it removes it. */
    private void offerToRemoveTvApp() {
        if (getPreferences(MODE_PRIVATE).getBoolean("keepTvApp", false)) return;
        try {
            getPackageManager().getPackageInfo(TV_APP, 0);
        } catch (PackageManager.NameNotFoundException e) {
            return;
        }
        new AlertDialog.Builder(this)
                .setMessage(R.string.remove_tv_app)
                .setPositiveButton(R.string.remove, (dialog, which) ->
                        startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + TV_APP))))
                .setNegativeButton(R.string.keep, (dialog, which) ->
                        getPreferences(MODE_PRIVATE).edit().putBoolean("keepTvApp", true).apply())
                .show();
    }

    /** Once: for the notification that pauses and resumes playback. */
    private void askForNotifications() {
        if (Build.VERSION.SDK_INT < 33 || getPreferences(MODE_PRIVATE).getBoolean("asked", false)) return;
        getPreferences(MODE_PRIVATE).edit().putBoolean("asked", true).apply();
        requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, ASK_NOTIFICATIONS);
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void createWebView(String url) {
        web = new PlayingWebView(this);
        web.setBackgroundColor(Color.BLACK);
        root.removeAllViews();
        root.addView(web);
        root.addView(offline);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);

        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(
                    web, script, Collections.singleton("https://*.youtube.com"));
            WebViewCompat.addDocumentStartJavaScript(
                    web, micScript, Collections.singleton("https://*.youtube.com"));
        } else {
            Toast.makeText(this, R.string.old_webview, Toast.LENGTH_LONG).show();
        }
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)
                && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            WebViewCompat.addWebMessageListener(web, "gclaudetubePlayback",
                    Collections.singleton("https://*.youtube.com"),
                    (view, message, origin, mainFrame, reply) -> {
                        if (mainFrame && view == web) onPlaybackMessage(message.getData());
                    });
            WebViewCompat.addDocumentStartJavaScript(
                    web, playbackScript, Collections.singleton("https://*.youtube.com"));
        }
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.loadUrl(url);
    }

    /** Android tells a WebView that it is hidden when the screen goes off, and YouTube then pauses. */
    private static class PlayingWebView extends WebView {
        PlayingWebView(Context context) {
            super(context);
        }

        @Override
        protected void onWindowVisibilityChanged(int visibility) {
            super.onWindowVisibilityChanged(PlaybackService.isActive() ? View.VISIBLE : visibility);
        }
    }

    private void onPlaybackMessage(String json) {
        try {
            JSONObject state = new JSONObject(json);
            PlaybackService.update(this, this, state.getBoolean("playing"),
                    state.optString("title"), state.optString("author"));
        } catch (JSONException e) {
            // Not from playback.js.
        }
    }

    @Override
    public void setPlaying(boolean play) {
        web.evaluateJavascript("window.__gclaudetubePlay && __gclaudetubePlay(" + play + ")", null);
    }

    @Override
    public void onPlaybackServiceStopped() {
        if (!started) web.onPause();
    }

    /** For WebViews that cannot run the filter before the page. It installs itself only once. */
    private void inject(WebView view) {
        String url = view.getUrl();
        if (url != null && Hosts.under(Uri.parse(url).getHost(), "youtube.com")) {
            view.evaluateJavascript(script, null);
        }
    }

    private class Client extends WebViewClient {
        @Override
        public void onPageStarted(WebView view, String url, Bitmap icon) {
            inject(view);
        }

        @Override
        public void onPageCommitVisible(WebView view, String url) {
            inject(view);
        }

        @Override
        public void onPageFinished(WebView view, String url) {
            inject(view);
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            Uri uri = request.getUrl();
            String host = uri.getHost();
            if (!request.isForMainFrame()) return false;
            // "Open in the YouTube app" links would leave the ad filter behind.
            if (!"https".equals(uri.getScheme()) && !"http".equals(uri.getScheme())) return true;
            if (Hosts.under(host, "youtube.com") || Hosts.under(host, "youtu.be")
                    || Hosts.under(host, "google.com") || Hosts.under(host, "google.co.il")) {
                return false;
            }
            if (request.hasGesture()) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, uri).addCategory(Intent.CATEGORY_BROWSABLE));
                } catch (ActivityNotFoundException e) {
                    // No browser: stay on the page.
                }
            }
            return true;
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
            if (request.isForMainFrame()) offline.setVisibility(View.VISIBLE);
        }

        @Override
        @TargetApi(26) // Older versions never call it.
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            leaveFullscreen();
            PlaybackService.stop(MobileActivity.this);
            String url = view.getUrl();
            root.removeAllViews();
            view.destroy();
            if (!detail.didCrash()) {
                // Android closed the page to free memory, usually while the app was in the background.
                createWebView(url != null ? url : HOME);
                return true;
            }
            createWebView(HOME);
            // Wait for a touch, so that a page that keeps crashing does not reload forever.
            web.stopLoading();
            web.loadUrl("about:blank");
            offline.setOnClickListener(v -> {
                v.setVisibility(View.GONE);
                web.loadUrl(HOME);
            });
            offline.setVisibility(View.VISIBLE);
            return true;
        }
    }

    private class Chrome extends WebChromeClient {
        @Override
        public void onProgressChanged(WebView view, int progress) {
            inject(view);
        }

        @Override
        public void onShowCustomView(View view, CustomViewCallback done) {
            if (fullscreen != null) {
                done.onCustomViewHidden();
                return;
            }
            fullscreen = view;
            fullscreenDone = done;
            web.setVisibility(View.GONE);
            root.setPadding(0, 0, 0, 0);
            root.addView(view);
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                    | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR);
        }

        @Override
        public void onHideCustomView() {
            leaveFullscreen();
        }

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            if (Hosts.under(request.getOrigin().getHost(), "youtube.com")) {
                for (String r : request.getResources()) {
                    if (PermissionRequest.RESOURCE_PROTECTED_MEDIA_ID.equals(r)) {
                        request.grant(new String[]{r});
                        return;
                    }
                    if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) {
                        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                                == PackageManager.PERMISSION_GRANTED) {
                            request.grant(new String[]{r});
                        } else {
                            if (micRequest != null) micRequest.deny();
                            micRequest = request;
                            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, ASK_MIC);
                        }
                        return;
                    }
                }
            }
            request.deny();
        }

        @Override
        public void onPermissionRequestCanceled(PermissionRequest request) {
            if (micRequest == request) micRequest = null;
        }

        @Override
        public Bitmap getDefaultVideoPoster() {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        if (code != ASK_MIC) return;
        boolean granted = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
        if (!granted) Toast.makeText(this, R.string.mic_denied, Toast.LENGTH_LONG).show();
        if (micRequest == null) return;
        if (granted) micRequest.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
        else micRequest.deny();
        micRequest = null;
    }

    private void leaveFullscreen() {
        if (fullscreen == null) return;
        root.removeView(fullscreen);
        fullscreen = null;
        fullscreenDone.onCustomViewHidden();
        fullscreenDone = null;
        web.setVisibility(View.VISIBLE);
        getWindow().getDecorView().setSystemUiVisibility(0);
        setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
        root.requestApplyInsets();
    }

    @Override
    @SuppressWarnings("deprecation") // The replacement needs Android 13.
    public void onBackPressed() {
        if (fullscreen != null) leaveFullscreen();
        else if (offline.getVisibility() != View.VISIBLE && web.canGoBack()) web.goBack();
        else if (PlaybackService.isActive()) moveTaskToBack(true); // Closing would stop the song.
        else super.onBackPressed();
    }

    @Override
    protected void onStart() {
        super.onStart();
        started = true;
        web.onResume();
        updater.check();
    }

    @Override
    protected void onPause() {
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onStop() {
        started = false;
        if (PlaybackService.isActive()) leaveFullscreen(); // A full-screen video always stops when hidden.
        else web.onPause();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        PlaybackService.stop(this);
        root.removeAllViews();
        web.destroy();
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
