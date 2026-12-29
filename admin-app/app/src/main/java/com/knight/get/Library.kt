package com.knight.get

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.Mac
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class Cfg(val name: String, val account: String, val bucket: String, val access: String, val secret: String)

/** An error that trying again will not fix, such as refused keys. */
class Fatal(message: String) : IOException(message)

class Prepared(val song: JSONObject, val added: Boolean)

/** Reads and writes the same R2 bucket, in the same format, as the knight-music admin page. */
object Library {
    var cfg: Cfg? = null
        private set

    /** Songs uploaded to the bucket that are not in the library list yet. */
    var pending by mutableIntStateOf(0)
        private set

    private lateinit var dir: File
    private val listFile get() = File(dir, "library-cache.json")
    private val tagFile get() = File(dir, "library-cache.etag")
    private val outFile get() = File(dir, "outbox.json")

    // ------------------------------------------------------------------ saved keys

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("r2", null) as SecretKey?)?.let { return it }
        return KeyGenerator.getInstance("AES", "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("r2", KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build())
            generateKey()
        }
    }

    private fun prefs(c: Context) = c.getSharedPreferences("r2", 0)

    fun load(c: Context) {
        dir = c.filesDir
        val saved = prefs(c).getString("cfg", null)
        if (saved != null) cfg = runCatching {
            val b = Base64.decode(saved, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
            val j = JSONObject(String(cipher.doFinal(b, 12, b.size - 12)))
            Cfg(j.getString("n"), j.getString("a"), j.getString("b"), j.getString("k"), j.getString("s"))
        }.getOrNull()
        pending = outbox().size
    }

    fun connect(c: Context, next: Cfg) {
        val old = cfg
        cfg = next
        val db = try { read().first } catch (e: Exception) { cfg = old; throw e }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val json = JSONObject().put("n", next.name).put("a", next.account).put("b", next.bucket)
            .put("k", next.access).put("s", next.secret).toString()
        prefs(c).edit().putString("cfg",
            Base64.encodeToString(cipher.iv + cipher.doFinal(json.toByteArray()), Base64.NO_WRAP)).apply()
        remember(db)
    }

    fun disconnect(c: Context) {
        cfg = null
        prefs(c).edit().clear().apply()
        listFile.delete(); tagFile.delete(); outFile.delete(); imgs = null
        synchronized(this) { box = mutableListOf(); mem = null; pending = 0 }
    }

    // ------------------------------------------------------------------ talking to R2

    private class Reply(val code: Int, val body: String, val etag: String?)

    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun hash(type: String, b: ByteArray) = hex(MessageDigest.getInstance(type).digest(b))
    private fun hmac(k: ByteArray, s: String) =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); doFinal(s.toByteArray()) }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) {
                val n = input.read(buffer)
                if (n < 0) break
                md.update(buffer, 0, n)
            }
        }
        return hex(md.digest())
    }

    /** Opens a signed connection (AWS Signature V4, which R2 uses). */
    private fun open(method: String, path: String, headers: Map<String, String>): HttpURLConnection {
        val c = cfg ?: throw Fatal("Connect your bucket first")
        val host = "${c.account}.r2.cloudflarestorage.com"
        val now = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US)
            .apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val day = now.take(8)
        val signed = "host;x-amz-content-sha256;x-amz-date"
        val canonical = "$method\n/${c.bucket}/$path\n\nhost:$host\nx-amz-content-sha256:UNSIGNED-PAYLOAD\n" +
            "x-amz-date:$now\n\n$signed\nUNSIGNED-PAYLOAD"
        val scope = "$day/auto/s3/aws4_request"
        var k = "AWS4${c.secret}".toByteArray()
        for (part in listOf(day, "auto", "s3", "aws4_request")) k = hmac(k, part)
        val signature = hex(hmac(k, "AWS4-HMAC-SHA256\n$now\n$scope\n${hash("SHA-256", canonical.toByteArray())}"))
        val con = URL("https://$host/${c.bucket}/$path").openConnection() as HttpURLConnection
        con.requestMethod = method
        con.connectTimeout = 20000
        con.readTimeout = 60000
        con.setRequestProperty("Accept-Encoding", "identity")
        con.setRequestProperty("x-amz-content-sha256", "UNSIGNED-PAYLOAD")
        con.setRequestProperty("x-amz-date", now)
        con.setRequestProperty("Authorization",
            "AWS4-HMAC-SHA256 Credential=${c.access}/$scope, SignedHeaders=$signed, Signature=$signature")
        headers.forEach(con::setRequestProperty)
        return con
    }

    /** A busy network or R2 is tried again a few times. Refused keys are not. */
    private fun <T> retrying(block: () -> T): T {
        var last: IOException? = null
        for (i in 0 until 4) {
            try { return block() }
            catch (e: Fatal) { throw e }
            catch (e: IOException) { last = e; if (i < 3) Thread.sleep(1500L shl i) }
        }
        throw last ?: IOException("Failed")
    }

    private fun s3(
        method: String, path: String, body: ByteArray? = null,
        headers: Map<String, String> = emptyMap(), file: File? = null,
    ): Reply = retrying {
        val con = open(method, path, headers)
        try {
            if (file != null) {
                con.doOutput = true
                con.setFixedLengthStreamingMode(file.length())
                con.outputStream.use { out -> file.inputStream().use { it.copyTo(out, 65536) } }
            } else if (body != null) {
                con.doOutput = true
                con.setFixedLengthStreamingMode(body.size)
                con.outputStream.use { it.write(body) }
            }
            val code = con.responseCode
            val etag = con.getHeaderField("ETag")?.removePrefix("W/")
            val text = if (code < 400 && code != 304 && method != "HEAD") con.inputStream.use { it.readBytes().decodeToString() } else ""
            if (code == 403) throw Fatal("R2 refused the keys")
            if (code == 429 || code >= 500) throw IOException("R2 is busy ($code)")
            if (code >= 400 && code != 404 && code != 412) throw Fatal("R2 error $code")
            if (code == 404 && method == "PUT") throw Fatal("Bucket not found")
            Reply(code, text, etag)
        } finally { con.disconnect() }
    }

    /** Downloads one file from the bucket, carrying on from where an earlier try stopped. */
    fun download(path: String, to: File, size: Long, keepGoing: () -> Boolean, progress: (Int) -> Unit) {
        to.parentFile?.mkdirs()
        retrying { downloadOnce(path, to, size, keepGoing, progress) }
    }

    private fun downloadOnce(path: String, to: File, size: Long, keepGoing: () -> Boolean, progress: (Int) -> Unit) {
        val part = File(to.path + ".part")
        if (size > 0 && part.length() > size) part.delete()
        val have = part.length()
        val con = open("GET", path, if (have > 0) mapOf("Range" to "bytes=$have-") else emptyMap())
        try {
            val code = con.responseCode
            if (code == 416) { part.delete(); throw IOException("Restarting the download") }
            if (code == 403) throw Fatal("R2 refused the keys")
            if (code == 404) throw Fatal("The file is not in the bucket")
            if (code != 200 && code != 206) throw IOException("R2 error $code")
            var done = if (code == 206) have else 0L
            var last = -1
            con.inputStream.use { input ->
                FileOutputStream(part, code == 206).use { out ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        if (!keepGoing()) throw InterruptedException()
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (size > 0) {
                            val p = (done * 100 / size).toInt().coerceIn(0, 100)
                            if (p != last) { last = p; progress(p) }
                        }
                    }
                }
            }
        } finally { con.disconnect() }
        if (size > 0 && part.length() != size) {
            if (part.length() > size) part.delete()
            throw IOException("The download was cut off")
        }
        if (!part.renameTo(to)) throw IOException("Could not save the file")
    }

    // ------------------------------------------------------------------ the library list

    @Volatile private var mem: List<JSONObject>? = null

    private fun listOf(db: JSONObject): List<JSONObject> {
        val a = db.getJSONArray("songs")
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    /** Keeps a copy of the list on the phone so it can be shown with no internet. */
    @Synchronized
    private fun remember(db: JSONObject) {
        val tmp = File(listFile.path + ".tmp")
        tmp.writeText(db.toString())
        tmp.renameTo(listFile)
        tagFile.delete()
        mem = listOf(db)
        imgs = imageKeysOf(db)
    }

    @Volatile private var imgs: Set<String>? = null
    private fun imageKeysOf(db: JSONObject): Set<String> = db.optJSONObject("artistImages")?.keys()?.asSequence()?.toSet().orEmpty()

    /** Artists that already have a picture (by [Names.key]). */
    @Synchronized
    fun imageKeys(): Set<String> {
        imgs?.let { return it }
        val keys = runCatching { imageKeysOf(JSONObject(listFile.readText())) }.getOrDefault(emptySet())
        imgs = keys
        return keys
    }

    /** Uploads artist pictures (already square JPEGs) and records them, without replacing any that exist. */
    fun addArtistPictures(pictures: Map<String, ByteArray>): Int {
        if (pictures.isEmpty()) return 0
        val long = "public, max-age=31536000, immutable"
        val paths = pictures.mapValues { (_, b) ->
            val path = "covers/${hash("SHA-1", b).take(20)}.jpg"
            s3("PUT", path, b, mapOf("Content-Type" to "image/jpeg", "Cache-Control" to long))
            path
        }
        var added = 0
        change(mutate = { db ->
            val images = db.getJSONObject("artistImages")
            added = 0
            for ((k, v) in paths) if (!images.has(k)) { images.put(k, v); added++ }
        })
        return added
    }

    @Synchronized
    fun cachedSongs(): List<JSONObject> {
        mem?.let { return it }
        val list = runCatching { listOf(JSONObject(listFile.readText())) }.getOrDefault(emptyList())
        mem = list
        return list
    }

    /** The list as the bucket has it now, with the tag R2 gave it (null when the file does not exist yet). */
    fun read(): Pair<JSONObject, String?> {
        val tag = s3("HEAD", "library.json").etag
        var r = s3("GET", "library.json")
        val missing = r.code == 404
        if (missing) r = s3("GET", "songs.json")
        val db = if (r.code == 404) JSONObject().put("version", 1) else JSONObject(r.body)
        if (!db.has("songs")) db.put("songs", JSONArray())
        if (!db.has("artistImages")) db.put("artistImages", JSONObject())
        return db to if (missing) null else tag ?: r.etag
    }

    /** Updates the saved list. Nothing is downloaded when the bucket's copy has not changed. */
    fun refresh(): List<JSONObject> {
        val have = if (listFile.exists() && tagFile.exists()) tagFile.readText().trim() else ""
        var r = s3("GET", "library.json", headers = if (have.isEmpty()) emptyMap() else mapOf("If-None-Match" to have))
        if (r.code == 304) return cachedSongs()
        val missing = r.code == 404
        if (missing) r = s3("GET", "songs.json")
        val db = if (r.code == 404) JSONObject().put("version", 1) else JSONObject(r.body)
        if (!db.has("songs")) db.put("songs", JSONArray())
        if (!db.has("artistImages")) db.put("artistImages", JSONObject())
        remember(db)
        if (!missing) r.etag?.let { tagFile.writeText(it) }
        return cachedSongs()
    }

    /** Saves only if nobody else saved in between, otherwise reads again and retries. */
    fun change(mutate: (JSONObject) -> Unit = {}, edit: (MutableList<JSONObject>) -> Unit = {}): JSONObject {
        repeat(8) { attempt ->
            val (db, tag) = read()
            val list = listOf(db).toMutableList()
            edit(list)
            mutate(db)
            db.put("songs", JSONArray(list)).put("updatedAt", System.currentTimeMillis())
            val body = db.toString().toByteArray()
            val headers = mutableMapOf("Content-Type" to "application/json", "Cache-Control" to "no-cache")
            if (tag == null) headers["If-None-Match"] = "*" else headers["If-Match"] = tag
            if (s3("PUT", "library.json", body, headers).code != 412) {
                runCatching { // old app versions still read songs.json
                    val app = s3("GET", "app.json")
                    if (app.code == 404 || JSONObject(app.body).optBoolean("legacy", true))
                        s3("PUT", "songs.json", body, headers - "If-Match" - "If-None-Match")
                }
                remember(db)
                return db
            }
            Thread.sleep(300L * (attempt + 1) + (Math.random() * 300).toLong())
        }
        throw IOException("Another admin is saving. Try again.")
    }

    private fun usedText(db: JSONObject) =
        db.getJSONArray("songs").toString().replace("\\/", "/") + db.getJSONObject("artistImages").toString().replace("\\/", "/")

    private fun deleteUnused(db: JSONObject, songs: List<JSONObject>) {
        val used = usedText(db)
        for (s in songs) for (name in listOf("file", "cover")) {
            val path = s.str(name)
            if (path.isNotEmpty() && path !in used) s3("DELETE", path)
        }
    }

    fun edit(id: String, title: String, artists: String, category: String?) {
        val names = Names.parseCredit(artists, comma = true)
        if (title.isBlank() || names.isEmpty()) return
        val canon = Names.canon(names, cachedSongs().filter { it.str("id") != id })
        change { list ->
            list.find { it.str("id") == id }?.let { s ->
                s.put("title", title.trim()).put("artist", canon[0]).put("artists", JSONArray(canon))
                    .put("credit", canon.joinToString(", "))
                when (category) {
                    null -> {}
                    "" -> { s.remove("category"); s.remove("catBy") }
                    else -> s.put("category", category).put("catBy", "admin")
                }
            }
        }
    }

    fun deleteMany(songs: List<JSONObject>) {
        if (songs.isEmpty()) return
        val ids = songs.map { it.str("id") }.toSet()
        val db = change { list -> list.removeAll { it.str("id") in ids } }
        deleteUnused(db, songs)
    }

    // ------------------------------------------------------------------ uploading new songs

    private var box: MutableList<JSONObject>? = null

    @Synchronized
    private fun outbox(): MutableList<JSONObject> {
        box?.let { return it }
        val list = runCatching {
            val a = JSONArray(outFile.readText())
            MutableList(a.length()) { a.getJSONObject(it) }
        }.getOrDefault(mutableListOf())
        box = list
        return list
    }

    @Synchronized
    private fun saveOutbox() {
        val a = JSONArray()
        outbox().forEach { a.put(it) }
        val tmp = File(outFile.path + ".tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(outFile)
        pending = outbox().size
    }

    @Synchronized
    private fun stage(song: JSONObject) { outbox().add(song); saveOutbox() }

    @Synchronized
    fun staged(): Int = outbox().size

    private fun mime(ext: String) = when (ext.lowercase()) {
        "m4a", "mp4" -> "audio/mp4"
        "mp3" -> "audio/mpeg"
        "opus", "ogg" -> "audio/ogg"
        "webm" -> "audio/webm"
        "aac" -> "audio/aac"
        "flac" -> "audio/flac"
        "wav" -> "audio/wav"
        else -> "application/octet-stream"
    }

    fun square(f: File): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(f.path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > 1400 && bounds.outHeight / sample > 1400) sample *= 2
        val b = BitmapFactory.decodeFile(f.path, BitmapFactory.Options().apply { inSampleSize = sample }) ?: return null
        val side = minOf(b.width, b.height)
        val cut = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
        val size = minOf(side, 600)
        return ByteArrayOutputStream().also {
            Bitmap.createScaledBitmap(cut, size, size, true).compress(Bitmap.CompressFormat.JPEG, 85, it)
        }.toByteArray()
    }

    /**
     * Uploads the song and its cover, then keeps the song in a list on the phone.
     * The library file itself is saved later, a few songs at a time, by [flush].
     */
    fun prepare(audio: File, thumb: File?, info: JSONObject): Prepared {
        val known = outbox().toList() + cachedSongs()
        val meta = Names.fromInfo(info, audio.nameWithoutExtension) { Online.splitName(it) }
        val artists = Names.canon(meta.artists, known)
        val artist = artists[0]
        val title = meta.title
        val id = sha256(audio).take(16)
        val wanted = Names.songKey(title, artist)
        known.firstOrNull { it.str("id") == id || wanted.isNotEmpty() && Names.songKey(it) == wanted }
            ?.let { return Prepared(it, false) }

        val ext = audio.extension.lowercase()
        val file = "music/$id.$ext"
        val long = "public, max-age=31536000, immutable"
        s3("PUT", file, headers = mapOf("Content-Type" to mime(ext), "Cache-Control" to long), file = audio)

        val coverBytes = thumb?.let { runCatching { square(it) }.getOrNull() } ?: Covers.generated(artist)
        val cover = "covers/${hash("SHA-1", coverBytes).take(20)}.jpg"
        if (known.none { it.str("cover") == cover })
            s3("PUT", cover, coverBytes, mapOf("Content-Type" to "image/jpeg", "Cache-Control" to long))
        runCatching { Offline.putCover(cover, coverBytes) }

        val genre = info.optJSONArray("genres")?.optString(0).orEmpty().ifEmpty { info.str("genre") }
        val year = info.opt("release_year")
        val song = JSONObject().put("id", id).put("title", title).put("artist", artist)
            .put("artists", JSONArray(artists)).put("credit", artists.joinToString(", ")).put("album", info.str("album"))
            .put("year", if (year == null || year == JSONObject.NULL) JSONObject.NULL else year).put("genre", genre)
            .put("durationSec", Math.round(info.optDouble("duration", 0.0) * 10) / 10.0).put("size", audio.length())
            .put("format", ext).put("file", file).put("cover", cover)
            .put("addedAt", System.currentTimeMillis()).put("addedBy", cfg?.name.orEmpty())
        stage(song)
        return Prepared(song, true)
    }

    /** Adds the uploaded songs to the library list in one save. Returns how many were added. */
    fun flush(): Int {
        val batch = synchronized(this) { outbox().toList() }
        if (batch.isEmpty()) return 0
        var added = 0
        var skipped = emptyList<JSONObject>()
        val db = change { list ->
            val ids = HashSet(list.map { it.str("id") })
            val keys = HashSet(list.map { Names.songKey(it) }.filter { it.isNotEmpty() })
            val accept = mutableListOf<JSONObject>()
            val skip = mutableListOf<JSONObject>()
            for (s in batch) {
                val k = Names.songKey(s)
                if (s.str("id") in ids || (k.isNotEmpty() && k in keys)) skip.add(s)
                else {
                    accept.add(s)
                    ids.add(s.str("id"))
                    if (k.isNotEmpty()) keys.add(k)
                }
            }
            list.addAll(0, accept)
            added = accept.size
            skipped = skip
        }
        synchronized(this) {
            val sent = batch.map { it.str("id") }.toSet()
            outbox().removeAll { it.str("id") in sent }
            saveOutbox()
        }
        // A song that turned out to be a copy leaves its files behind in the bucket: remove them.
        runCatching { deleteUnused(db, skipped) }
        return added
    }
}
