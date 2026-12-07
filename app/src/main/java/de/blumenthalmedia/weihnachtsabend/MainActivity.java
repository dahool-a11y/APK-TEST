package de.blumenthalmedia.weihnachtsabend;

import android.app.Activity;
import android.app.Presentation;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.hardware.display.DisplayManager;
import android.provider.Settings;
import android.view.Display;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;

/**
 * Kleine, vollständig offline arbeitende Hülle für die Weihnachtsabend-Web-App.
 *
 * Die Web-Dateien werden als Assets mitgeliefert und über eine lokale
 * https-Adresse ausgeliefert. Das sorgt für einen sicheren WebView-Kontext
 * (localStorage funktioniert zuverlässig) und verhindert jede Netzwerkanfrage.
 * Für die Fernseher-Übertragung läuft optional ein kleiner HTTP-Server im
 * lokalen WLAN (nur solange die Übertragung aktiv ist); die App selbst lädt
 * nichts aus dem Internet.
 */
public class MainActivity extends Activity {

    private static final String APP_HOST = "appassets.androidplatform.net";
    private static final String APP_URL = "https://" + APP_HOST + "/assets/www/index.html";
    private static final String ASSET_PREFIX = "/assets/";

    private WebView webView;
    private TvServer tvServer;
    private DisplayManager displayManager;
    private TvPresentation presentation;
    private volatile String lastPush = "null";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        int background = Color.rgb(7, 27, 22);
        getWindow().setStatusBarColor(background);
        getWindow().setNavigationBarColor(background);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE
        );

        webView = new WebView(this);
        webView.setBackgroundColor(background);
        configure(webView, null);

        webView.addJavascriptInterface(new TvBridge(), "AndroidTV");
        webView.loadUrl(APP_URL);
        setContentView(webView);

        // Miracast / Smart View: sobald ein drahtloser Bildschirm verbunden ist,
        // zeigt die App darauf automatisch die TV-Ansicht.
        displayManager = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        if (displayManager != null) {
            displayManager.registerDisplayListener(displayListener, null);
            updatePresentation();
        }
    }

    private void configure(WebView view, final Runnable onPageFinished) {
        WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setTextZoom(100);
        settings.setJavaScriptCanOpenWindowsAutomatically(false);
        settings.setSupportMultipleWindows(false);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(false);

        view.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (uri != null && APP_HOST.equals(uri.getHost())) {
                    String path = uri.getPath();
                    if (path != null && path.startsWith(ASSET_PREFIX)) {
                        String assetPath = path.substring(ASSET_PREFIX.length());
                        try {
                            InputStream stream = getAssets().open(assetPath);
                            return new WebResourceResponse(mimeType(assetPath), "UTF-8", stream);
                        } catch (IOException error) {
                            return notFound();
                        }
                    }
                }
                return notFound();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest request) {
                Uri uri = request.getUrl();
                return uri == null || !APP_HOST.equals(uri.getHost());
            }

            @Override
            public void onPageFinished(WebView v, String url) {
                if (onPageFinished != null) onPageFinished.run();
            }
        });
    }

    private final DisplayManager.DisplayListener displayListener = new DisplayManager.DisplayListener() {
        @Override
        public void onDisplayAdded(int displayId) {
            updatePresentation();
        }

        @Override
        public void onDisplayRemoved(int displayId) {
            updatePresentation();
        }

        @Override
        public void onDisplayChanged(int displayId) {
            updatePresentation();
        }
    };

    private void updatePresentation() {
        if (displayManager == null || isFinishing()) return;
        Display[] displays = displayManager.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        Display target = displays.length > 0 ? displays[0] : null;

        if (presentation != null
                && (target == null
                || presentation.getDisplay().getDisplayId() != target.getDisplayId()
                || !presentation.isShowing())) {
            try {
                presentation.dismiss();
            } catch (Exception ignored) {
                // schon geschlossen
            }
            presentation = null;
        }
        if (presentation == null && target != null) {
            try {
                TvPresentation shown = new TvPresentation(this, target);
                shown.show();
                presentation = shown;
            } catch (Exception error) {
                presentation = null;
            }
        }
    }

    /** Zeigt die TV-Ansicht auf dem drahtlosen Zweitbildschirm. */
    private final class TvPresentation extends Presentation {
        private WebView tvView;

        TvPresentation(Context context, Display display) {
            super(context, display);
        }

        @Override
        protected void onCreate(Bundle savedInstanceState) {
            super.onCreate(savedInstanceState);
            tvView = new WebView(getContext());
            tvView.setBackgroundColor(Color.rgb(7, 27, 22));
            configure(tvView, new Runnable() {
                @Override
                public void run() {
                    send(lastPush);
                }
            });
            setContentView(tvView);
            tvView.loadUrl(APP_URL + "?tv=1");
        }

        @Override
        protected void onStop() {
            if (tvView != null) {
                tvView.destroy();
                tvView = null;
            }
            super.onStop();
        }

        void send(String json) {
            if (tvView == null || json == null) return;
            tvView.evaluateJavascript(
                    "window.__tvReceive&&window.__tvReceive(" + JSONObject.quote(json) + ")", null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePresentation();
    }

    @Override
    protected void onDestroy() {
        if (displayManager != null) displayManager.unregisterDisplayListener(displayListener);
        if (presentation != null) {
            try {
                presentation.dismiss();
            } catch (Exception ignored) {
                // egal
            }
            presentation = null;
        }
        if (tvServer != null) tvServer.stop();
        super.onDestroy();
    }

    private void keepScreenOn(final boolean on) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        });
    }

    /** Brücke zur Web-App: startet/stoppt die Fernseher-Übertragung. */
    private final class TvBridge {
        @JavascriptInterface
        public synchronized String start() {
            try {
                if (tvServer == null) tvServer = new TvServer(getAssets());
                String url = tvServer.start();
                keepScreenOn(true);
                return url;
            } catch (Exception error) {
                return "ERR";
            }
        }

        @JavascriptInterface
        public synchronized void stop() {
            if (tvServer != null) tvServer.stop();
            keepScreenOn(false);
        }

        @JavascriptInterface
        public String status() {
            return tvServer == null ? "" : tvServer.status();
        }

        @JavascriptInterface
        public int clients() {
            return tvServer == null ? 0 : tvServer.clientCount();
        }

        @JavascriptInterface
        public void push(final String json) {
            if (json == null) return;
            lastPush = json;
            if (tvServer != null) tvServer.push(json);
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    if (presentation != null) presentation.send(json);
                }
            });
        }

        /** Öffnet die Android-Systemliste "Bildschirm übertragen" (Miracast / Smart View). */
        @JavascriptInterface
        public void castSettings() {
            runOnUiThread(new Runnable() {
                @Override
                public void run() {
                    String[] actions = {
                            Settings.ACTION_CAST_SETTINGS,
                            "android.settings.WIFI_DISPLAY_SETTINGS",
                            Settings.ACTION_WIRELESS_SETTINGS
                    };
                    for (String action : actions) {
                        try {
                            startActivity(new Intent(action));
                            return;
                        } catch (Exception ignored) {
                            // nächste Variante probieren
                        }
                    }
                }
            });
        }

        @JavascriptInterface
        public boolean presenting() {
            return presentation != null && presentation.isShowing();
        }
    }

    private static WebResourceResponse notFound() {
        return new WebResourceResponse(
                "text/plain",
                "UTF-8",
                404,
                "Not Found",
                null,
                new ByteArrayInputStream("Not found".getBytes())
        );
    }

    private static String mimeType(String path) {
        String lower = path.toLowerCase();
        if (lower.endsWith(".html")) return "text/html";
        if (lower.endsWith(".css")) return "text/css";
        if (lower.endsWith(".js")) return "application/javascript";
        if (lower.endsWith(".json") || lower.endsWith(".webmanifest")) return "application/manifest+json";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }
}
