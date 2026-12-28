package com.knight.get

import android.app.Application
import android.content.ContentValues
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.compose.runtime.*
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.*
import org.json.JSONObject
import java.io.File

data class Item(val url: String, val title: String, val by: String, val seconds: Int)

class Downloader(app: Application) : AndroidViewModel(app) {
    var query by mutableStateOf("")
    var audio by mutableStateOf(true)
    var soundCloud by mutableStateOf(false)
    var playlist by mutableStateOf(false)
    var busy by mutableStateOf(true)
    var status by mutableStateOf("Starting…")
    var results by mutableStateOf(listOf<Item>())
    val picked = mutableStateListOf<String>()
    val progress = mutableStateMapOf<String, String>()
    private var ready = false
    private var job: Job? = null

    private lateinit var setup: Job

    init {
        Library.load(app)
        task {
            YoutubeDL.getInstance().init(getApplication())
            FFmpeg.getInstance().init(getApplication())
            ready = true
            status = "Search a song or paste a link"
        }
        setup = job!!
    }

    private fun task(block: suspend CoroutineScope.() -> Unit) {
        busy = true
        job = viewModelScope.launch {
            try { withContext(Dispatchers.IO, block) }
            catch (e: CancellationException) { status = "Stopped"; throw e }
            catch (e: YoutubeDL.CanceledException) { status = "Stopped" }
            catch (e: Exception) { status = e.message?.substringAfter("ERROR: ")?.take(300) ?: "Failed" }
            finally { busy = false }
        }
    }

    fun search() {
        val q = query.trim()
        if (!ready || busy || q.isEmpty()) return
        status = "Searching…"
        task {
            val link = Regex("https?://\\S+").find(q)?.value
            val target = link ?: "${if (soundCloud) "scsearch" else "ytsearch"}20:$q"
            val request = YoutubeDLRequest(target).apply {
                addOption("--flat-playlist")
                addOption("-J")
                addOption(if (playlist) "--yes-playlist" else "--no-playlist")
                addOption("--playlist-end", "100")
            }
            val json = JSONObject(YoutubeDL.getInstance().execute(request).out)
            val entries = json.optJSONArray("entries")
            val list = if (entries == null) listOf(json)
                else (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
            results = list.mapNotNull { e ->
                val url = e.optString("webpage_url").ifEmpty { e.optString("url") }
                if (url.isEmpty()) null else Item(
                    url, e.optString("title").ifEmpty { url.substringAfterLast('/').replace('-', ' ') },
                    e.optString("channel").ifEmpty { e.optString("uploader") }, e.optDouble("duration", 0.0).toInt())
            }.distinctBy { it.url }
            picked.clear()
            progress.clear()
            if (link != null && results.size == 1) picked.add(results[0].url)
            status = if (results.isEmpty()) "Nothing found" else "${results.size} found. Tap to select."
        }
    }

    var queueStatus by mutableStateOf("")
    var downloading by mutableStateOf(false)
    private val queue = ArrayDeque<Pair<Item, Int>>()
    private var worker: Job? = null

    // height 0 means audio only
    fun grab(item: Item, height: Int) {
        if (queue.any { it.first.url == item.url }) return
        queue.add(item to height)
        progress[item.url] = "Waiting"
        queueStatus = "Added: ${item.title}"
        if (!downloading) pump()
    }

    fun download() {
        results.filter { it.url in picked }.forEach { grab(it, if (audio) 0 else 1080) }
        picked.clear()
    }

    private fun pump() {
        downloading = true
        worker = viewModelScope.launch {
            var saved = 0
            var failed = ""
            while (queue.isNotEmpty()) {
                val (item, height) = queue.first()
                queueStatus = "Downloading ${item.title} (${queue.size} left)"
                try {
                    withContext(Dispatchers.IO) { setup.join(); fetch(item, height) }
                    progress[item.url] = "Saved"
                    saved++
                } catch (e: CancellationException) { throw e }
                catch (e: YoutubeDL.CanceledException) { break }
                catch (e: Exception) {
                    failed = e.message?.substringAfter("ERROR: ")?.take(150) ?: "Failed"
                    progress[item.url] = "Failed"
                }
                queue.removeFirstOrNull()
            }
            queueStatus = "$saved done" + if (failed.isEmpty()) "" else ". Failed: $failed"
            downloading = false
        }
    }

    private fun fetch(item: Item, height: Int) {
        val app = getApplication<Application>()
        val dir = File(app.cacheDir, "job").apply { deleteRecursively(); mkdirs() }
        val request = YoutubeDLRequest(item.url).apply {
            addOption("-o", "${dir.absolutePath}/%(title).150B.%(ext)s")
            addOption("--no-playlist")
            addOption("--no-mtime")
            addOption("--embed-metadata")
            addOption("--concurrent-fragments", "4")
            if (height == 0) {
                // m4a sources are kept as they are, so there is no slow re-encode
                addOption("-f", "bestaudio[ext=m4a]/bestaudio/best")
                addOption("-x")
                addOption("--audio-format", "m4a")
                addOption("--embed-thumbnail")
                addOption("--write-thumbnail")
                addOption("--write-info-json")
                addOption("--convert-thumbnails", "jpg")
            } else {
                addOption("-S", "res:$height,vcodec:h264,acodec:m4a")
                addOption("--merge-output-format", "mp4")
            }
        }
        YoutubeDL.getInstance().execute(request, ID) { percent, _, _ ->
            if (percent >= 0) {
                progress[item.url] = "${percent.toInt()}%"
                queueStatus = "${percent.toInt()}%  ${item.title}"
            }
        }
        val files = dir.listFiles().orEmpty()
        val file = files.filter { it.extension !in listOf("json", "jpg", "webp", "png") }
            .maxByOrNull { it.length() } ?: error("No file was produced")
        if (height == 0 && Library.cfg != null) {
            progress[item.url] = "Uploading"
            queueStatus = "Uploading ${item.title}"
            val info = files.firstOrNull { it.name.endsWith(".info.json") }
            Library.upload(file, files.firstOrNull { it.extension == "jpg" },
                JSONObject(info?.readText() ?: "{}"))
            dir.deleteRecursively()
            return
        }
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE,
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, "Download/KnightGet")
        }
        val uri = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not save the file")
        app.contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        dir.deleteRecursively()
    }

    fun stop() {
        worker?.cancel()
        YoutubeDL.getInstance().destroyProcessById(ID)
        queue.clear()
        progress.clear()
        downloading = false
        queueStatus = "Stopped"
    }

    fun update() {
        if (!ready || busy || downloading) return
        status = "Updating yt-dlp…"
        task {
            YoutubeDL.getInstance().updateYoutubeDL(getApplication(), YoutubeDL.UpdateChannel.STABLE)
            status = "yt-dlp is up to date"
        }
    }

    private companion object { const val ID = "download" }
}
