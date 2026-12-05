package de.blumenthalmedia.weihnachtsabend;

import android.app.Activity;
import android.graphics.Color;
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

        WebSettings settings = webView.getSettings();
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
        settings.setMediaPlaybackRequiresUserGesture(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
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
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                return uri == null || !APP_HOST.equals(uri.getHost());
            }
        });

        webView.addJavascriptInterface(new TvBridge(), "AndroidTV");
        webView.loadUrl(APP_URL);
        setContentView(webView);
    }

    @Override
    protected void onDestroy() {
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
        public void push(String json) {
            if (tvServer != null) tvServer.push(json);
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
        if (lower.endsWith(".ico")) return "image/x-icon";
        return "application/octet-stream";
    }
}
