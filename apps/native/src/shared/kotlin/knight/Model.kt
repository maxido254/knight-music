package knight

import androidx.compose.runtime.*
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLDecoder
import java.net.URLEncoder

class Tags(val title: String = "", val artist: String = "", val album: String = "", val duration: Double = 0.0, val cover: ByteArray? = null)

class Pending(val file: File, val tags: Tags, val id: String, val auto: Boolean = false) {
    /** Measured now, because a published download's file is removed afterwards. */
    val bytes = file.length()
    var title by mutableStateOf(tags.title)
    var artists by mutableStateOf(tags.artist)
    var status by mutableStateOf("Ready")
}

class Fetched(val file: File, val thumb: File?, val info: JSONObject)

class Found(val url: String, val title: String, val by: String) {
    var picked by mutableStateOf(false)
    var status by mutableStateOf("")
}

val AUDIO = listOf("mp3", "m4a", "aac", "flac", "ogg", "opus", "wav")

class Model(private val scope: CoroutineScope) {
    var cfg by mutableStateOf(Config.load())
    /** "back" or "new" while the welcome screen is showing; empty otherwise. */
    var welcome by mutableStateOf(if (cfg.ready) "back" else "")
    var lib by mutableStateOf(Cache.savedList())
    var used by mutableStateOf<Long?>(null)
    var message by mutableStateOf("")
    var busy by mutableStateOf(false)

    val queue = mutableStateListOf<Pending>()
    val results = mutableStateListOf<Found>()

    val player = Player { next(ended = true) }.also { pl ->
        // A call, another music app or unplugged headphones pause the song; it carries on by itself after a short interruption.
        pl.onFocus = { what ->
            when (what) {
                "pause" -> if (isPlaying) { pl.pause(); isPlaying = false; interrupted = true }
                "stop", "unplug" -> if (isPlaying) { pl.pause(); isPlaying = false }
                "resume" -> if (interrupted && !isPlaying) { pl.resume(); isPlaying = true }
            }
            if (what != "pause") interrupted = false
        }
    }
    private var interrupted = false
    init { player.yields = !File(Platform.dataDir, "no-yield").exists() }
    var playing by mutableStateOf<Song?>(null)
    var isPlaying by mutableStateOf(false)
    var position by mutableStateOf(0.0)
    var length by mutableStateOf(0.0)
    var volume by mutableStateOf(1f)
    var shuffle by mutableStateOf(false)
    var repeat by mutableStateOf(false)
    private var playList = emptyList<Song>()
    private var loading: Job? = null

    /** Off by default: only songs that were played are kept on the phone. On: every song is saved. */
    private val keepFlag = File(Platform.dataDir, "keep-all")
    var keepAll by mutableStateOf(keepFlag.exists())
        private set
    fun saveAll(on: Boolean) {
        keepAll = on
        if (on) keepFlag.writeText("1") else keepFlag.delete()
    }
    /** Music keeps playing when the app is left. On unless switched off. */
    private val noBackground = File(Platform.dataDir, "no-background")
    var background by mutableStateOf(!noBackground.exists())
        private set
    fun chooseBackground(on: Boolean) { background = on; if (on) noBackground.delete() else noBackground.writeText("1") }
    /** The music pauses when another app starts playing, or a call comes in. On unless switched off. */
    private val noYield = File(Platform.dataDir, "no-yield")
    var yields by mutableStateOf(!noYield.exists())
        private set
    fun chooseYields(on: Boolean) { yields = on; player.yields = on; if (on) noYield.delete() else noYield.writeText("1") }
    /** Called when the app leaves the screen. */
    fun hidden() { if (!background && isPlaying) toggle() }
    private var serviceOn = false
    var savedBytes by mutableStateOf(0L)
    var savedCount by mutableStateOf(0)
    fun measureSaved() { scope.launch(Dispatchers.IO) { savedBytes = Cache.songBytes(); savedCount = Cache.songCount() } }
    fun clearSaved() { scope.launch(Dispatchers.IO) { Cache.clearSongs(); savedBytes = 0; savedCount = 0 } }

    var editing by mutableStateOf<Song?>(null)
    var ringing by mutableStateOf<Song?>(null)
    var showDupes by mutableStateOf(false)
    private var libraryTag: String? = null
    private var usedAt = 0L

    // The phone keeps working in the background while this is above zero.
    private var active = 0
    private fun begin() = synchronized(this) { if (active++ == 0) Platform.keepAlive(true) }
    private fun end() = synchronized(this) { if (--active <= 0) { active = 0; Platform.keepAlive(false) } }

    /** What the genre sorter and the picture finder use. */
    val hub = object : Hub {
        override fun songs(): List<JSONObject> = runCatching {
            val a = JSONObject(Cache.rawList() ?: return emptyList()).optJSONArray("songs") ?: return emptyList()
            (0 until a.length()).map { a.getJSONObject(it) }
        }.getOrDefault(emptyList())

        override fun change(edit: (MutableList<JSONObject>) -> Unit) {
            val text = retrying { R2(cfg).update { db -> db.put("songs", JSONArray(songsOf(db).toMutableList().also(edit))) } }
            apply(text)
        }

        override fun imageKeys(): Set<String> = lib.artistImages.keys

        override fun addPictures(pictures: Map<String, ByteArray>): Int {
            val r2 = R2(cfg)
            val paths = pictures.mapValues { (_, bytes) ->
                val path = "covers/${sha(bytes, "SHA-1").take(20)}.jpg"
                val tmp = File.createTempFile("pic", null, Platform.dataDir).apply { writeBytes(bytes) }
                try { retrying { r2.put(path, tmp, "image/jpeg") } } finally { tmp.delete() }
                path
            }
            var added = 0
            val text = retrying {
                added = 0
                r2.update { db ->
                    val images = db.getJSONObject("artistImages")
                    for ((k, v) in paths) if (!images.has(k)) { images.put(k, v); added++ }
                }
            }
            apply(text)
            return added
        }

        override fun busy() = active > 0
        override fun changed() {}
    }

    init {
        Cache.clearParts()
        scope.launch(Dispatchers.IO) { delay(1500); cleanDownloads(); if (cfg.ready) { backupSignIn(); recover() } }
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
                val want = background && playing != null
                if (want != serviceOn) { serviceOn = want; Platform.playService(want) }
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
                    // Only with "Save all songs" on does the app download songs nobody played.
                    for (path in if (keepAll) wanted else emptyList()) {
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
            // One small request says whether anything changed. The whole list is only fetched when it did.
            val tag = io { r2.call("HEAD", "library.json").etag }
            if (tag == null || tag != libraryTag) {
                val text = io { r2.read().first.toString() }
                val fresh = parseLibrary(text)
                if (fresh != lib) { Cache.saveList(text); lib = fresh }
                libraryTag = tag
            }
            // Counting the bucket means listing every file, so it is done rarely.
            if (used == null || System.currentTimeMillis() - usedAt > 15 * 60_000L) {
                used = io { r2.usedBytes() }
                usedAt = System.currentTimeMillis()
            }
            Auto.start(hub)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            if (e is R2Error) toast(e.message!!) // no internet: stay quiet and use the saved list
        }
    }

    /** [restored] is true when the sign-in was found saved from an earlier install. */
    fun connect(next: Config, onDone: () -> Unit, restored: Boolean = false) = work {
        io { R2(next).read() }
        cfg = next
        io { Platform.saveVault(next.json()) }
        welcome = if (restored) "back" else "new"
        onDone()
        refresh()
    }

    /** Writes the sign-in again, so a copy outside the app exists for the next install to find. */
    fun backupSignIn() { scope.launch(Dispatchers.IO) { if (cfg.ready) runCatching { Platform.saveVault(cfg.json()) } } }

    fun disconnect() {
        player.stop(); playing = null
        cfg = Config(); lib = Library(); used = null; libraryTag = null; welcome = ""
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
            // Pause pressed while the song was still loading must hold.
            if (!isPlaying) player.pause()
            if (!local.isFile) io { Cache.get(cfg.publicUrl, song.file) }
        }
    }

    /** Saves a copy of the song in the phone's own Music folder. It is fetched first if it was never played here. */
    fun saveToPhone(song: Song) = work {
        val msg = io {
            val f = Cache.file(song.file).takeIf { it.isFile } ?: Cache.get(cfg.publicUrl, song.file) ?: return@io "Could not get this song. Check your connection."
            Platform.exportSong(f, (song.credit.ifEmpty { "Unknown" } + " - " + song.title))
        }
        toast(msg)
    }

    fun toggle() {
        interrupted = false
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

    /** Tries again with a pause when the network drops or R2 is busy, so a poor connection does not lose work. */
    private fun <T> retrying(block: () -> T): T {
        var wait = 1000L
        for (attempt in 1..4) {
            try { return block() }
            catch (e: R2Error) { if ((e.code < 500 && e.code != 429) || attempt == 4) throw e }
            catch (e: IOException) { if (attempt == 4) throw e }
            Thread.sleep(wait)
            wait *= 3
        }
        error("unreachable")
    }

    private fun putImage(r2: R2, image: File): String {
        val small = Platform.shrink(image.readBytes()) ?: error("Could not read that picture")
        return putCover(r2, small)
    }

    private fun putCover(r2: R2, small: ByteArray): String {
        val path = "covers/${sha(small, "SHA-1").take(20)}.jpg"
        val tmp = File.createTempFile("cover", null, Platform.dataDir).apply { writeBytes(small) }
        try {
            retrying { r2.put(path, tmp, "image/jpeg") }
            tmp.copyTo(Cache.file(path), overwrite = true)
        } finally { tmp.delete() }
        return path
    }

    fun edit(song: Song, title: String, artists: String, album: String, genre: String, picture: File?, onDone: () -> Unit) = work("Saved") {
        val names = Names.parseCredit(artists, comma = true).ifEmpty { listOf("Unknown Artist") }
        val text = io {
            val r2 = R2(cfg)
            val cover = picture?.let { putImage(r2, it) }
            retrying {
                r2.update { db ->
                    songsOf(db).filter { it.optString("id") == song.id }.forEach {
                        it.put("title", title.trim().ifEmpty { song.title }).put("album", album.trim())
                            .put("artist", names[0]).put("artists", JSONArray(names)).put("credit", names.joinToString(", "))
                        if (cover != null) it.put("cover", cover)
                        // A genre picked by hand is kept; "Automatic" hands the song back to the sorter.
                        if (genre.isNotBlank()) it.put("category", genre).put("catBy", "admin")
                        else if (it.str("catBy") == "admin") { it.put("category", ""); it.remove("catBy") }
                    }
                }
            }
        }
        apply(text)
        onDone()
    }

    fun delete(song: Song) = deleteMany(listOf(song))

    fun deleteMany(songs: List<Song>) = work(if (songs.size == 1) "Deleted" else "${songs.size} songs deleted") {
        val ids = songs.map { it.id }.toSet()
        val text = io {
            val r2 = R2(cfg)
            val saved = retrying { r2.update { db -> db.put("songs", JSONArray(songsOf(db).filter { it.optString("id") !in ids })) } }
            val left = parseLibrary(saved)
            val inUse = (left.songs.flatMap { listOf(it.cover, it.file) } + left.artistImages.values).toSet()
            songs.flatMap { listOf(it.file, it.cover) }.filter { it.isNotEmpty() && it !in inUse }.distinct()
                .forEach { runCatching { r2.call("DELETE", it) } }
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
    private fun fileId(f: File): String {
        val d = java.security.MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input -> val buf = ByteArray(64 * 1024); while (true) { val n = input.read(buf); if (n < 0) break; d.update(buf, 0, n) } }
        return d.digest().joinToString("") { "%02x".format(it) }.take(16)
    }

    private class Prep(val tags: Tags, val id: String, val key: String)

    /** Adds music files to the upload list. Names are tidied and artists spelled like the rest of the library, as on the web admin. */
    fun add(files: List<File>, extra: Map<File, Fetched> = emptyMap(), auto: Boolean = false) = work {
        val known = io { hub.songs() }
        val keys = known.map { Names.songKey(it) }.filter { it.isNotEmpty() }.toHashSet()
        var skipped = 0
        for (f in files) {
            if (f.extension.lowercase() !in AUDIO) { toast("${f.name}: not a music file"); continue }
            val fx = extra[f]
            val prep = io {
                val read = Platform.readTags(f)
                val base = f.nameWithoutExtension.replace('_', ' ')
                val info = fx?.info ?: JSONObject()
                if (info.str("title").isEmpty()) info.put("title", read.title.ifBlank { base })
                if (read.artist.isNotBlank() && info.str("artist").isEmpty()) info.put("artist", read.artist)
                if (read.title.isNotBlank() && info.str("track").isEmpty()) info.put("track", read.title)
                val meta = Names.fromInfo(info, base) { Online.splitName(it) }
                val artists = Names.canon(meta.artists, known)
                val cover = read.cover ?: fx?.thumb?.let { t -> runCatching { t.readBytes() }.getOrNull() }
                val seconds = read.duration.takeIf { it > 0 } ?: info.optDouble("duration", 0.0)
                Prep(Tags(meta.title, artists.joinToString(", "), read.album.ifBlank { info.str("album") }, seconds, cover),
                    fileId(f), Names.songKey(meta.title, artists[0]))
            }
            val p = Pending(f, prep.tags, prep.id, auto)
            if (lib.songs.any { it.id == prep.id } || queue.any { it.id == prep.id } ||
                (prep.key.isNotEmpty() && prep.key in keys)) p.status = "Already there"
            if (prep.key.isNotEmpty()) keys.add(prep.key)
            // A download that is already in the library is not kept, or it would come back at every start.
            // Songs that are already in the library are not listed again, so the list only shows what is new.
            if (p.status == "Already there" && auto) { tidy(p); skipped++; continue }
            queue.add(p)
        }
        if (skipped > 0) toast("$skipped already in your library")
    }

    private fun mime(ext: String) = when (ext) { "mp3" -> "audio/mpeg"; "m4a" -> "audio/mp4"; else -> "audio/$ext" }

    /** Sends one song and its cover. The list is changed afterwards, for several songs at once. */
    private fun upload(p: Pending): JSONObject {
        val r2 = R2(cfg)
        val ext = p.file.extension.lowercase()
        val path = "music/${p.id}.$ext"
        retrying { r2.put(path, p.file, mime(ext)) }
        val names = Names.parseCredit(p.artists, comma = true).ifEmpty { listOf("Unknown Artist") }
        val coverBytes = p.tags.cover?.let { Platform.shrink(it) } ?: Platform.generatedCover(names[0])
        val cover = putCover(r2, coverBytes)
        return JSONObject().put("id", p.id).put("title", p.title.trim().ifEmpty { p.file.nameWithoutExtension })
            .put("artist", names[0]).put("artists", JSONArray(names)).put("credit", names.joinToString(", "))
            .put("album", p.tags.album).put("durationSec", Math.round(p.tags.duration * 10) / 10.0).put("size", p.file.length())
            .put("format", ext).put("file", path).put("cover", cover)
            .put("addedAt", System.currentTimeMillis()).put("addedBy", cfg.name)
    }

    /** Downloaded files are removed once they are in the library. */
    private fun tidy(p: Pending) {
        val root = File(Platform.dataDir, "downloads")
        if (!p.file.path.startsWith(root.path)) return
        val dir = p.file.parentFile
        if (dir != null && dir != root) dir.deleteRecursively() else p.file.delete()
    }

    private suspend fun commit(staged: MutableList<Pair<Pending, JSONObject>>) {
        if (staged.isEmpty()) return
        val batch = staged.toList()
        staged.clear()
        try {
            val added = HashSet<String>()
            val text = io {
                retrying {
                    added.clear()
                    R2(cfg).update { db ->
                        val songs = songsOf(db)
                        val ids = songs.map { it.optString("id") }.toHashSet()
                        val keys = songs.map { Names.songKey(it) }.filter { it.isNotEmpty() }.toHashSet()
                        val fresh = mutableListOf<JSONObject>()
                        for ((_, s) in batch) {
                            val k = Names.songKey(s)
                            if (s.optString("id") in ids || (k.isNotEmpty() && k in keys)) continue
                            fresh += s; ids += s.optString("id"); added += s.optString("id")
                            if (k.isNotEmpty()) keys += k
                        }
                        db.put("songs", JSONArray(fresh + songs))
                    }
                }
            }
            apply(text)
            for ((p, _) in batch) { p.status = if (p.id in added) "Published" else "Already there"; tidy(p) }
            if (added.isNotEmpty()) toast("${added.size} published")
            // Finished downloads leave the list by themselves a few seconds later.
            val done = batch.map { it.first }.filter { it.auto }
            if (done.isNotEmpty()) scope.launch { delay(6000); queue.removeAll(done.filter { it.status == "Published" || it.status == "Already there" }) }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            for ((p, _) in batch) p.status = "Failed"
            toast(e.message ?: "Could not save the list")
        }
    }

    /** Uploads the waiting songs and adds them to the library ten at a time, like the web admin. */
    fun publish(onlyAuto: Boolean = false) = work {
        val todo = queue.filter { (it.status == "Ready" || it.status == "Failed") && (!onlyAuto || it.auto) }
        if (todo.isEmpty()) return@work
        begin()
        try {
            val staged = mutableListOf<Pair<Pending, JSONObject>>()
            for (p in todo) {
                p.status = "Uploading…"
                try {
                    staged += p to io { upload(p) }
                    p.status = "Added to the list soon…"
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    p.status = "Failed"; toast(e.message ?: "Upload failed")
                }
                if (staged.size >= 10) commit(staged)
            }
            commit(staged)
            used?.let { usedAt = 0 }
        } finally { end() }
    }

    /** Picks up songs that were downloaded but not yet published when the app was closed or stopped. */
    /** Removes the folders of downloads that were cut off, which hold no finished song. */
    private fun cleanDownloads() {
        val root = File(Platform.dataDir, "downloads")
        root.listFiles()?.filter { it.isDirectory && System.currentTimeMillis() - it.lastModified() > 120_000 }?.forEach { dir ->
            if (dir.walkTopDown().none { it.isFile && it.extension.lowercase() in AUDIO }) dir.deleteRecursively()
        }
    }

    private suspend fun recover() {
        val root = File(Platform.dataDir, "downloads")
        val files = root.walkTopDown().filter { it.isFile && it.extension.lowercase() in AUDIO }.toList()
            .filter { f -> queue.none { it.file == f } }
        if (files.isEmpty()) return
        val extra = files.associateWith { f ->
            val dir = f.parentFile
            val info = dir?.listFiles()?.firstOrNull { it.name.endsWith(".info.json") }
                ?.let { runCatching { JSONObject(it.readText()) }.getOrNull() } ?: JSONObject()
            Fetched(f, dir?.listFiles()?.firstOrNull { it.extension.lowercase() in listOf("jpg", "jpeg", "png", "webp") }, info)
        }
        add(files, extra, auto = true).join()
        publish(true).join()
    }

    // ---------------------------------------------------------------- download from the laptop
    /** The laptop is tried first when it is filled in. When it does not answer, the phone's own downloader takes over. */
    private val serverFilled get() = cfg.dlServer.isNotBlank() && cfg.dlPassword.isNotEmpty()
    private var serverDownUntil = 0L
    private val serverUsable get() = serverFilled && (!Ytdl.available || System.currentTimeMillis() > serverDownUntil)
    private fun <T> viaServer(server: () -> T, phone: () -> T): T {
        if (!serverUsable) return phone()
        return try { server().also { serverDownUntil = 0L } }
        catch (e: Exception) {
            if (e is CancellationException || !Ytdl.available) throw e
            // Skip the server for a few minutes, so the next songs do not each wait for it.
            serverDownUntil = System.currentTimeMillis() + 3 * 60_000
            phone()
        }
    }

    private fun laptop(path: String, body: JSONObject): okhttp3.Response {
        var url = cfg.dlServer.trim().trimEnd('/')
        require(url.isNotEmpty() && cfg.dlPassword.isNotEmpty()) { "Fill in the server address and password first." }
        if (!url.startsWith("http")) url = "https://$url"
        val r = http.newBuilder().connectTimeout(5, java.util.concurrent.TimeUnit.SECONDS).build().newCall(Request.Builder().url(url + path)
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
        val link = query.trim()
        // One pasted video link needs no search: it is picked and ready to download straight away.
        if (Ytdl.available && link.startsWith("http") && listOf("list=", "/playlist", "/sets/", "/album").none { it in link }) {
            results.clear()
            results.add(Found(link, link, "Link").apply { picked = true })
            return@work
        }
        if (server != cfg.dlServer || password != cfg.dlPassword) {
            if (server != cfg.dlServer) serverDownUntil = 0L
            cfg = cfg.copy(dlServer = server, dlPassword = password)
            if (cfg.ready) Platform.saveVault(cfg.json())
        }
        results.clear()
        val found = io {
            viaServer({
                laptop("/list", JSONObject().put("query", query).put("playlist", true).put("site", site)).use { r ->
                    val a = JSONObject(r.body!!.string()).getJSONArray("songs")
                    (0 until a.length()).map { a.getJSONObject(it) }.map { Found(it.getString("url"), it.getString("title"), it.optString("by")) }
                }
            }, { Ytdl.search(query, site) })
        }
        results.addAll(found)
    }

    fun download(onDone: () -> Unit) = work {
        begin()
        try {
            val files = java.util.Collections.synchronizedList(mutableListOf<File>())
            val extra = java.util.Collections.synchronizedMap(mutableMapOf<File, Fetched>())
            // Two songs are fetched at the same time: the wait for one is spent downloading the other.
            val turn = kotlinx.coroutines.sync.Semaphore(2)
            coroutineScope {
              results.filter { it.picked }.map { item -> async {
               turn.acquire()
               try {
                item.status = "Downloading…"
                try {
                    val got = io {
                        viaServer({
                            laptop("/get", JSONObject().put("url", item.url)).use { r ->
                                val name = URLDecoder.decode((r.header("X-Filename") ?: "song.mp3").replace("+", "%2B"), "UTF-8")
                                val out = File(File(Platform.dataDir, "downloads").apply { mkdirs() }, File(name).name)
                                try { out.outputStream().use { r.body!!.byteStream().copyTo(it) } } catch (e: Exception) { out.delete(); throw e }
                                Fetched(out, null, JSONObject())
                            }
                        }, { Ytdl.fetch(item.url) })
                    }
                    files += got.file; extra[got.file] = got
                    item.status = "Downloaded"; item.picked = false
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    item.status = e.message ?: "Failed"
                }
               } finally { turn.release() }
              } }.awaitAll()
            }
            if (files.isNotEmpty()) {
                add(files, extra, auto = true).join()
                onDone()
                // Downloaded songs are published by themselves, so they are in the library without another tap.
                if (cfg.ready) publish(true).join()
            }
        } finally { end() }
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
