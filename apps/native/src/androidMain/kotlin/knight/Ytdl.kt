package knight

import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONObject
import java.io.File
import java.io.IOException
import kotlin.concurrent.thread

/** yt-dlp running on the phone itself, so no laptop server is needed. */
object Ytdl {
    const val available = true
    private var ready = false
    private var updating = false

    private val stamp get() = File(Platform.dataDir, "ytdlp-updated")

    @Synchronized
    private fun start() {
        if (ready) return
        YoutubeDL.getInstance().init(Platform.app)
        FFmpeg.getInstance().init(Platform.app)
        ready = true
    }

    /** Starts the engine early and refreshes yt-dlp about once a day, on the side, so a download never waits for it. */
    fun warmUp(force: Boolean = false) {
        if (updating) return
        updating = true
        thread(name = "ytdlp-warmup", priority = Thread.MIN_PRIORITY) {
            try {
                start()
                val last = stamp.takeIf { it.isFile }?.readText()?.trim()?.toLongOrNull() ?: 0L
                if (force || System.currentTimeMillis() - last > 24L * 3600 * 1000) {
                    YoutubeDL.getInstance().updateYoutubeDL(Platform.app, YoutubeDL.UpdateChannel.STABLE)
                    stamp.writeText(System.currentTimeMillis().toString())
                }
            } catch (_: Exception) {
            } finally { updating = false }
        }
    }

    private fun YoutubeDLRequest.common() {
        addOption("--no-warnings")
        addOption("--force-ipv4")
        addOption("--socket-timeout", "12")
    }

    fun search(query: String, site: String): List<Found> {
        start()
        val q = query.trim()
        val target = if (q.startsWith("http")) q else (if (site == "soundcloud") "scsearch12:" else "ytsearch12:") + q
        val request = YoutubeDLRequest(target).apply {
            common()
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

    /**
     * Downloads the audio as it is stored (m4a), with no conversion, which is the fast way.
     * Three tries: YouTube's phone client (rarely throttled), the normal client, then any audio converted to m4a.
     */
    fun fetch(url: String): Fetched {
        start()
        val dir = File(Platform.dataDir, "downloads/${System.nanoTime()}").apply { mkdirs() }
        var last: Exception? = null
        for (plan in 0..2) {
            dir.listFiles()?.forEach { it.delete() }
            val request = YoutubeDLRequest(url).apply {
                common()
                addOption("--no-playlist")
                addOption("--no-mtime")
                addOption("--continue")
                addOption("--retries", "10")
                addOption("--fragment-retries", "10")
                addOption("--concurrent-fragments", "4")
                // YouTube slows long single downloads; asking for the file in 10 MB pieces keeps it at full speed.
                addOption("--http-chunk-size", "10M")
                // The phone client needs no web page, so skipping it saves several seconds before the download starts.
                if (plan == 0) addOption("--extractor-args", "youtube:player_client=android_vr;player_skip=webpage,configs")
                addOption("--write-thumbnail")
                addOption("--write-info-json")
                if (plan < 2) addOption("-f", "bestaudio[ext=m4a]/bestaudio[ext=mp3]")
                else { addOption("-f", "bestaudio/best"); addOption("-x"); addOption("--audio-format", "m4a") }
                addOption("-o", dir.path + "/%(id)s.%(ext)s")
            }
            try {
                YoutubeDL.getInstance().execute(request)
                val audio = dir.listFiles()?.firstOrNull { it.extension in listOf("m4a", "mp3") } ?: throw IOException("Download failed")
                val info = dir.listFiles()?.firstOrNull { it.name.endsWith(".info.json") }
                    ?.let { runCatching { JSONObject(it.readText()) }.getOrNull() } ?: JSONObject()
                val thumb = dir.listFiles()?.firstOrNull { it.extension in listOf("jpg", "jpeg", "png", "webp") }
                return Fetched(audio, thumb, info)
            } catch (e: Exception) { last = e }
        }
        dir.deleteRecursively()
        throw last ?: IOException("Download failed")
    }
}
