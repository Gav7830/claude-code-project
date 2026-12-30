package com.noads.tv;

import android.annotation.SuppressLint;
import android.annotation.TargetApi;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.net.Uri;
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

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;

/** YouTube's mobile site with the ad filter, for phones. */
public class MobileActivity extends Activity {
    private static final String HOME = "https://m.youtube.com/";

    private FrameLayout root;
    private WebView web;
    private TextView offline;
    private String script;
    private View fullscreen;
    private WebChromeClient.CustomViewCallback fullscreenDone;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        script = readAsset("adblock.js");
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
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void createWebView(String url) {
        web = new WebView(this);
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
        } else {
            Toast.makeText(this, R.string.old_webview, Toast.LENGTH_LONG).show();
        }
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.loadUrl(url);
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
        public Bitmap getDefaultVideoPoster() {
            return Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888);
        }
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
        else super.onBackPressed();
    }

    @Override
    protected void onPause() {
        web.onPause();
        CookieManager.getInstance().flush();
        super.onPause();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
    }

    @Override
    protected void onDestroy() {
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
