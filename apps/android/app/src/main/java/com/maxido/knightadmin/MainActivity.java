package com.maxido.knightadmin;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.webkit.RenderProcessGoneDetail;
import android.os.Bundle;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/** The admin website in its own app. Offline playback comes from the site's service worker. */
public class MainActivity extends Activity {
    private static final String URL_APP = "https://maxido254.github.io/knight-music/";
    private static final int PICK = 1;
    private WebView web;
    private ValueCallback<Uri[]> picking;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);

        web.addJavascriptInterface(new Downloader(this, web), "KnightNative");
        web.setWebViewClient(new WebViewClient() {
            // Without this, Android closes the whole app when the page's process dies.
            @Override
            public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail detail) {
                ((android.view.ViewGroup) v.getParent()).removeView(v);
                v.destroy();
                recreate();
                return true;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (r.getUrl().toString().startsWith(URL_APP)) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (Exception ignored) { }
                return true;
            }

            @Override
            public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (!r.isForMainFrame()) return;
                v.loadDataWithBaseURL(null, "<body style='background:#000;color:#fff;text-align:center;padding-top:30vh'>"
                        + "<h3>Connect to the internet once to set up</h3><a style='color:#fc3' href='" + URL_APP
                        + "'>Try again</a></body>", "text/html", "utf-8", null);
            }
        });

        // WebChromeClient also gives the page its confirm boxes (used by Delete).
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (picking != null) picking.onReceiveValue(null);
                picking = callback;
                boolean images = String.join(",", params.getAcceptTypes()).contains("image");
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("*/*");
                i.putExtra(Intent.EXTRA_MIME_TYPES, images ? new String[]{"image/*"} : new String[]{"audio/*", "video/*"});
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try {
                    startActivityForResult(i, PICK);
                } catch (Exception e) {
                    picking = null;
                    return false;
                }
                return true;
            }
        });

        web.loadUrl(URL_APP);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        if (request != PICK || picking == null) return;
        Uri[] uris = null;
        if (result == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                uris = new Uri[data.getClipData().getItemCount()];
                for (int i = 0; i < uris.length; i++) uris[i] = data.getClipData().getItemAt(i).getUri();
            } else if (data.getData() != null) {
                uris = new Uri[]{data.getData()};
            }
        }
        picking.onReceiveValue(uris);
        picking = null;
    }

    @Override
    public void onBackPressed() {
        // Keep the app (and the music) running instead of closing it.
        moveTaskToBack(true);
    }
}
