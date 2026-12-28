package knight

import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File

/** yt-dlp running on the phone itself, so no laptop server is needed. */
object Ytdl {
    const val available = true
    private var ready = false
    private var updated = false

    @Synchronized
    private fun start() {
        if (!ready) {
            YoutubeDL.getInstance().init(Platform.app)
            FFmpeg.getInstance().init(Platform.app)
            ready = true
        }
        // Sites change often: fetch the newest yt-dlp when there is internet.
        if (!updated) updated = runCatching {
            YoutubeDL.getInstance().updateYoutubeDL(Platform.app, YoutubeDL.UpdateChannel.STABLE)
        }.isSuccess
    }

    fun search(query: String, site: String): List<Found> {
        start()
        val q = query.trim()
        val target = if (q.startsWith("http")) q else (if (site == "soundcloud") "scsearch20:" else "ytsearch20:") + q
        val request = YoutubeDLRequest(target).apply {
            addOption("--flat-playlist")
            addOption("--dump-single-json")
        }
        val json = JSONObject(YoutubeDL.getInstance().execute(request).out)
        val list = json.optJSONArray("entries")
        val items = if (list == null) listOf(json) else (0 until list.length()).map { list.getJSONObject(it) }
        return items.map {
            Found(it.optString("webpage_url").ifEmpty { it.optString("url") }, it.optString("title", "Untitled"),
                it.optString("uploader").ifEmpty { it.optString("channel") })
        }.filter { it.url.startsWith("http") }
    }

    fun fetch(url: String): File {
        start()
        val dir = File(Platform.dataDir, "downloads/${System.nanoTime()}").apply { mkdirs() }
        val request = YoutubeDLRequest(url).apply {
            addOption("--no-playlist")
            addOption("-x")
            addOption("--audio-format", "mp3")
            addOption("--embed-metadata")
            addOption("--embed-thumbnail")
            addOption("--convert-thumbnails", "jpg")
            addOption("-o", dir.path + "/%(title).150B.%(ext)s")
        }
        YoutubeDL.getInstance().execute(request)
        return dir.listFiles()?.firstOrNull { it.extension == "mp3" } ?: error("Download failed")
    }
}
