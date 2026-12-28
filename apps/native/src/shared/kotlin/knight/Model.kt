package knight

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.URLDecoder
import java.net.URLEncoder

class Tags(val title: String = "", val artist: String = "", val album: String = "", val duration: Double = 0.0, val cover: ByteArray? = null)

class Pending(val file: File, val tags: Tags, val id: String) {
    var title by mutableStateOf(tags.title)
    var artists by mutableStateOf(tags.artist)
    var status by mutableStateOf("Ready")
}

class Found(val url: String, val title: String, val by: String) {
    var picked by mutableStateOf(false)
    var status by mutableStateOf("")
}

val AUDIO = listOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav")

class Model(private val scope: CoroutineScope) {
    var cfg by mutableStateOf(Config.load())
    var lib by mutableStateOf(Cache.savedList())
    var used by mutableStateOf<Long?>(null)
    var message by mutableStateOf("")
    var busy by mutableStateOf(false)

    val queue = mutableStateListOf<Pending>()
    val results = mutableStateListOf<Found>()

    val player = Player { next(ended = true) }
    var playing by mutableStateOf<Song?>(null)
    var isPlaying by mutableStateOf(false)
    var position by mutableStateOf(0.0)
    var length by mutableStateOf(0.0)
    var volume by mutableStateOf(1f)
    var shuffle by mutableStateOf(false)
    var repeat by mutableStateOf(false)
    private var playList = emptyList<Song>()
    private var loading: Job? = null

    init {
        Cache.clearParts()
        scope.launch {
            while (true) {
                if (cfg.ready) refresh()
                delay(60_000)
            }
        }
        scope.launch {
            while (true) {
                position = player.position()
                length = player.duration()
                delay(500)
            }
        }
        // Quietly keeps every song on the device.
        scope.launch(Dispatchers.IO) {
            while (true) {
                val now = lib
                val url = cfg.publicUrl
                if (url.isNotBlank() && now.songs.isNotEmpty()) {
                    val wanted = (now.songs.flatMap { listOf(it.cover, it.file) } + now.artistImages.values).filter { it.isNotEmpty() }
                    Cache.prune(wanted.toSet())
                    for (path in wanted) {
                        if (lib !== now || !Platform.unmetered() || !Cache.room()) break
                        if (!Cache.has(path) && Cache.get(url, path) == null) delay(2000)
                    }
                }
                delay(30_000)
            }
        }
    }

    fun toast(text: String) {
        message = text
        scope.launch { delay(5000); if (message == text) message = "" }
    }

    private fun work(done: String = "", block: suspend () -> Unit) = scope.launch {
        busy = true
        try { block(); if (done.isNotEmpty()) toast(done) }
        catch (e: Exception) { if (e is CancellationException) throw e; toast(e.message ?: "Something went wrong") }
        finally { busy = false }
    }

    private suspend fun <T> io(block: () -> T) = withContext(Dispatchers.IO) { block() }

    private fun apply(text: String) { Cache.saveList(text); lib = parseLibrary(text) }

    suspend fun refresh() {
        try {
            val r2 = R2(cfg)
            val text = io { r2.read().first.toString() }
            val fresh = parseLibrary(text)
            if (fresh != lib) { Cache.saveList(text); lib = fresh }
            used = io { r2.usedBytes() }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (e is R2Error) toast(e.message!!) // no internet: stay quiet and use the saved list
        }
    }

    fun connect(next: Config, onDone: () -> Unit) = work("Connected") {
        io { R2(next).read() }
        cfg = next
        io { Platform.saveVault(next.json()) }
        refresh()
        onDone()
    }

    fun disconnect() {
        player.stop(); playing = null
        cfg = Config(); lib = Library(); used = null
        Platform.saveVault(null)
    }

    // ---------------------------------------------------------------- player
    fun play(song: Song, list: List<Song>) {
        playList = list
        playing = song
        player.stop()
        isPlaying = true
        loading?.cancel()
        loading = scope.launch {
            val local = Cache.file(song.file)
            val source = if (local.isFile) local.toURI().toString() else "${cfg.publicUrl.trimEnd('/')}/${song.file}"
            player.play(source, volume) { toast("Could not play this song"); isPlaying = false }
            if (!local.isFile) io { Cache.get(cfg.publicUrl, song.file) }
        }
    }

    fun toggle() {
        if (isPlaying) player.pause() else player.resume()
        isPlaying = !isPlaying
    }

    fun next(step: Int = 1, ended: Boolean = false) {
        val list = playList
        if (list.isEmpty()) return
        val at = list.indexOfFirst { it.id == playing?.id }
        val i = when {
            ended && repeat -> at.coerceAtLeast(0)
            shuffle -> list.indices.random()
            else -> (at + step + list.size) % list.size
        }
        play(list[i], list)
    }

    fun seek(seconds: Double) { player.seek(seconds); position = seconds }
    fun setLoudness(v: Float) { volume = v; player.volume(v) }

    // ---------------------------------------------------------------- editing
    private fun songsOf(db: JSONObject) = db.getJSONArray("songs").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }

    private fun putImage(r2: R2, image: File): String {
        val small = Platform.shrink(image.readBytes()) ?: error("Could not read that picture")
        val path = "covers/${sha(small, "SHA-1").take(20)}.jpg"
        val tmp = File(Platform.dataDir, "cover.tmp").apply { writeBytes(small) }
        r2.put(path, tmp, "image/jpeg")
        tmp.copyTo(Cache.file(path), overwrite = true)
        tmp.delete()
        return path
    }

    fun edit(song: Song, title: String, artists: String, album: String, picture: File?, onDone: () -> Unit) = work("Saved") {
        val names = splitArtists(artists).ifEmpty { listOf("Unknown Artist") }
        val text = io {
            val r2 = R2(cfg)
            val cover = picture?.let { putImage(r2, it) }
            r2.update { db ->
                songsOf(db).filter { it.optString("id") == song.id }.forEach {
                    it.put("title", title.trim().ifEmpty { song.title }).put("album", album.trim())
                        .put("artist", names[0]).put("artists", JSONArray(names)).put("credit", names.joinToString(", "))
                    if (cover != null) it.put("cover", cover)
                }
            }
        }
        apply(text)
        onDone()
    }

    fun delete(song: Song) = work("Deleted") {
        val text = io {
            val r2 = R2(cfg)
            var images = emptySet<String>()
            val saved = r2.update { db ->
                db.put("songs", JSONArray(songsOf(db).filter { it.optString("id") != song.id }))
            }
            parseLibrary(saved).let { l -> images = (l.songs.flatMap { listOf(it.cover, it.file) } + l.artistImages.values).toSet() }
            listOf(song.file, song.cover).filter { it.isNotEmpty() && it !in images }.forEach { r2.call("DELETE", it) }
            saved
        }
        apply(text)
    }

    fun artistPicture(artist: String, picture: File) = work("Picture saved") {
        val text = io {
            val r2 = R2(cfg)
            val path = putImage(r2, picture)
            r2.update { it.getJSONObject("artistImages").put(nameKey(artist), path) }
        }
        apply(text)
    }

    // ---------------------------------------------------------------- upload
    fun add(files: List<File>) = work {
        for (f in files) {
            if (f.extension.lowercase() !in AUDIO) { toast("${f.name}: not a music file"); continue }
            val (tags, id) = io {
                val read = Platform.readTags(f)
                val base = f.nameWithoutExtension.replace('_', ' ')
                val parts = base.split(" - ", limit = 2)
                Tags(read.title.ifBlank { parts.last().trim() },
                    read.artist.ifBlank { if (parts.size == 2) parts[0].trim() else "Unknown Artist" },
                    read.album, read.duration, read.cover) to sha(f.readBytes()).take(16)
            }
            val p = Pending(f, tags, id)
            if (lib.songs.any { it.id == id } || queue.any { it.id == id }) p.status = "Already there"
            queue.add(p)
        }
    }

    fun publish() = work {
        var done = 0
        for (p in queue.filter { it.status == "Ready" || it.status == "Failed" }) {
            p.status = "Uploading…"
            try {
                val text = io {
                    val r2 = R2(cfg)
                    val ext = p.file.extension.lowercase()
                    val path = "music/${p.id}.$ext"
                    r2.put(path, p.file, if (ext == "mp3") "audio/mpeg" else if (ext == "m4a") "audio/mp4" else "audio/$ext")
                    var cover: String? = null
                    p.tags.cover?.let { bytes ->
                        val tmp = File(Platform.dataDir, "tag.tmp").apply { writeBytes(bytes) }
                        cover = runCatching { putImage(r2, tmp) }.getOrNull()
                        tmp.delete()
                    }
                    val names = splitArtists(p.artists).ifEmpty { listOf("Unknown Artist") }
                    val song = JSONObject().put("id", p.id).put("title", p.title.trim().ifEmpty { p.file.nameWithoutExtension })
                        .put("artist", names[0]).put("artists", JSONArray(names)).put("credit", names.joinToString(", "))
                        .put("album", p.tags.album).put("durationSec", p.tags.duration).put("size", p.file.length())
                        .put("format", ext).put("file", path).put("cover", cover ?: JSONObject.NULL)
                        .put("addedAt", System.currentTimeMillis()).put("addedBy", cfg.name)
                    p.file.copyTo(Cache.file(path), overwrite = true)
                    r2.update { db ->
                        val rest = songsOf(db).filter { it.optString("id") != p.id }
                        db.put("songs", JSONArray(listOf(song) + rest))
                    }
                }
                apply(text)
                p.status = "Published"; done++
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                p.status = "Failed"; toast(e.message ?: "Upload failed")
            }
        }
        if (done > 0) { toast("$done published"); used = io { R2(cfg).usedBytes() } }
    }

    // ---------------------------------------------------------------- download from the laptop
    private fun laptop(path: String, body: JSONObject): okhttp3.Response {
        var url = cfg.dlServer.trim().trimEnd('/')
        require(url.isNotEmpty() && cfg.dlPassword.isNotEmpty()) { "Fill in the server address and password first." }
        if (!url.startsWith("http")) url = "https://$url"
        val r = http.newCall(Request.Builder().url(url + path)
            // The downloader only answers the admin website's origin.
            .header("Origin", "https://maxido254.github.io")
            .header("Authorization", "Bearer " + URLEncoder.encode(cfg.dlPassword, "UTF-8").replace("+", "%20"))
            .post(body.toString().toByteArray().toRequestBody("application/json".toMediaTypeOrNull())).build()).execute()
        if (!r.isSuccessful) {
            val why = runCatching { JSONObject(r.body!!.string()).getString("error") }.getOrDefault("Download server error ${r.code}")
            r.close(); error(why)
        }
        return r
    }

    fun search(server: String, password: String, query: String, site: String) = work {
        if (!Ytdl.available) cfg = cfg.copy(dlServer = server, dlPassword = password)
        results.clear()
        val found = io {
            if (Ytdl.available) return@io Ytdl.search(query, site)
            Platform.saveVault(cfg.json())
            laptop("/list", JSONObject().put("query", query).put("playlist", true).put("site", site)).use { r ->
                val a = JSONObject(r.body!!.string()).getJSONArray("songs")
                (0 until a.length()).map { a.getJSONObject(it) }.map { Found(it.getString("url"), it.getString("title"), it.optString("by")) }
            }
        }
        results.addAll(found)
    }

    fun download(onDone: () -> Unit) = work {
        val files = mutableListOf<File>()
        for (item in results.filter { it.picked }) {
            item.status = "Downloading…"
            try {
                files += io {
                    if (Ytdl.available) Ytdl.fetch(item.url) else laptop("/get", JSONObject().put("url", item.url)).use { r ->
                        val name = URLDecoder.decode((r.header("X-Filename") ?: "song.mp3").replace("+", "%2B"), "UTF-8")
                        val out = File(File(Platform.dataDir, "downloads").apply { mkdirs() }, File(name).name)
                        out.outputStream().use { r.body!!.byteStream().copyTo(it) }
                        out
                    }
                }
                item.status = "Downloaded"; item.picked = false
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                item.status = e.message ?: "Failed"
            }
        }
        if (files.isNotEmpty()) { add(files).join(); onDone() }
    }

    // ---------------------------------------------------------------- app updates
    fun loadRules(onLoaded: (JSONObject) -> Unit) = work {
        val r = io { R2(cfg).call("GET", "app.json") }
        onLoaded(if (r.code == 404) JSONObject() else JSONObject(r.body))
    }

    fun saveRules(min: String, note: String, auto: Boolean, legacy: Boolean) = work("Saved") {
        require(min.isEmpty() || min.matches(Regex("\\d+(\\.\\d+)*"))) { "Type the version with numbers and dots" }
        io {
            val r2 = R2(cfg)
            val old = r2.call("GET", "app.json")
            val was = old.code == 404 || JSONObject(old.body).optBoolean("legacy", true)
            // Same as the website: the first app reads songs.json, so give it a notice instead of the music when it is cut off.
            if (was != legacy || !legacy) {
                val text = if (legacy) r2.read().first.toString() else JSONObject().put("version", 1).put("artistImages", JSONObject())
                    .put("updatedAt", System.currentTimeMillis()).put("songs", JSONArray().put(JSONObject().put("id", "notice")
                        .put("title", note.ifEmpty { "Install the new K-night app to listen" }).put("artist", "K-night")
                        .put("artists", JSONArray().put("K-night")).put("credit", "K-night").put("album", "").put("durationSec", 0)
                        .put("size", 0).put("format", "mp3").put("file", "notice.mp3").put("cover", JSONObject.NULL)
                        .put("addedAt", System.currentTimeMillis()))).toString()
                r2.putJson("songs.json", text)
            }
            r2.putJson("app.json", JSONObject().put("minVersion", min).put("message", note).put("legacy", legacy).put("auto", auto).toString())
        }
    }
}
