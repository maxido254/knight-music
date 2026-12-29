package com.maxido.knightadmin;

import android.app.Activity;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebView;

import com.yausername.ffmpeg.FFmpeg;
import com.yausername.youtubedl_android.YoutubeDL;
import com.yausername.youtubedl_android.YoutubeDLRequest;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.RandomAccessFile;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** yt-dlp on the phone itself, offered to the website's Download tab as window.KnightNative. */
public class Downloader {
    private interface Work { JSONObject run() throws Exception; }

    private final Activity app;
    private final WebView web;
    private final ExecutorService queue = Executors.newSingleThreadExecutor(); // one at a time
    private boolean ready;
    private volatile File song;

    Downloader(Activity app, WebView web) {
        this.app = app;
        this.web = web;
    }

    private void prepare() throws Exception {
        if (ready) return;
        YoutubeDL.getInstance().init(app.getApplicationContext());
        FFmpeg.getInstance().init(app.getApplicationContext());
        try { // sites change often, so take the newest yt-dlp when the app starts
            YoutubeDL.getInstance().updateYoutubeDL(app.getApplicationContext(), YoutubeDL.UpdateChannel._STABLE);
        } catch (Exception ignored) { }
        ready = true;
    }

    private void answer(int id, Work work) {
        queue.execute(() -> {
            String error = "null";
            String result = "null";
            try {
                prepare();
                result = work.run().toString();
            } catch (Exception e) {
                String text = String.valueOf(e.getMessage());
                int at = text.indexOf("ERROR: ");
                if (at >= 0) text = text.substring(at + 7);
                error = JSONObject.quote(text.length() > 300 ? text.substring(0, 300) : text);
            }
            String js = "window.knightDone(" + id + "," + error + "," + result + ")";
            app.runOnUiThread(() -> {
                if (!app.isDestroyed()) web.evaluateJavascript(js, null);
            });
        });
    }

    private static boolean isLink(String s) {
        return s.startsWith("https://") || s.startsWith("http://");
    }

    @JavascriptInterface
    public void list(int id, String query, boolean playlist, String site) {
        answer(id, () -> {
            String q = query.trim();
            String target = isLink(q) ? q : ("soundcloud".equals(site) ? "scsearch" : "ytsearch") + "100:" + q;
            YoutubeDLRequest request = new YoutubeDLRequest(target);
            request.addOption("--flat-playlist");
            request.addOption("-J");
            request.addOption(playlist ? "--yes-playlist" : "--no-playlist");
            request.addOption("--playlist-end", "100");
            JSONObject info = new JSONObject(YoutubeDL.getInstance().execute(request).getOut());
            JSONArray entries = info.optJSONArray("entries");
            if (entries == null) entries = new JSONArray().put(info);
            JSONArray songs = new JSONArray();
            for (int i = 0; i < entries.length(); i++) {
                JSONObject e = entries.optJSONObject(i);
                if (e == null) continue;
                String url = e.optString("webpage_url", e.optString("url"));
                double seconds = e.optDouble("duration", 0);
                if (url.isEmpty() || seconds >= 1500 || "is_live".equals(e.optString("live_status"))) continue;
                String fallback = url.substring(url.lastIndexOf('/') + 1).replace('-', ' ');
                songs.put(new JSONObject()
                        .put("url", url)
                        .put("title", e.isNull("title") ? fallback : e.optString("title", fallback))
                        .put("duration", (int) seconds)
                        .put("by", e.isNull("channel") ? e.optString("uploader") : e.optString("channel", e.optString("uploader"))));
            }
            if (songs.length() == 0) throw new Exception("Nothing found");
            return new JSONObject().put("songs", songs);
        });
    }

    @JavascriptInterface
    public void get(int id, String url) {
        answer(id, () -> {
            if (!isLink(url)) throw new Exception("Not a link");
            clear();
            File folder = folder();
            folder.mkdirs();
            YoutubeDLRequest request = new YoutubeDLRequest(url);
            request.addOption("--no-playlist");
            request.addOption("--no-mtime");
            request.addOption("--match-filter", "!is_live & duration<?1500");
            request.addOption("-f", "bestaudio[ext=m4a]/bestaudio[ext=mp3]/bestaudio/best");
            request.addOption("-x");
            request.addOption("--audio-format", "m4a>m4a/mp3>mp3/mp3");
            request.addOption("--audio-quality", "128K");
            request.addOption("--embed-thumbnail");
            request.addOption("--convert-thumbnails", "jpg");
            request.addOption("-o", folder.getAbsolutePath() + "/%(artist&{} - |)s%(track,title).150B.%(ext)s");
            YoutubeDL.getInstance().execute(request);
            File[] files = folder.listFiles((d, name) -> name.endsWith(".m4a") || name.endsWith(".mp3"));
            if (files == null || files.length == 0) {
                throw new Exception("No sound was downloaded (live streams and videos over 25 minutes are skipped)");
            }
            song = files[0];
            return new JSONObject()
                    .put("name", song.getName())
                    .put("type", song.getName().endsWith(".m4a") ? "audio/mp4" : "audio/mpeg")
                    .put("size", song.length());
        });
    }

    /** The next piece of the downloaded song, as base64. */
    @JavascriptInterface
    public String read(double offset) {
        try (RandomAccessFile file = new RandomAccessFile(song, "r")) {
            file.seek((long) offset);
            byte[] piece = new byte[512 * 1024];
            int n = file.read(piece);
            return n <= 0 ? "" : Base64.encodeToString(Arrays.copyOf(piece, n), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    private File folder() {
        return new File(app.getCacheDir(), "song");
    }

    @JavascriptInterface
    public void clear() {
        File[] files = folder().listFiles();
        if (files != null) for (File f : files) f.delete();
        song = null;
    }
}
