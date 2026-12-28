package com.knight.get

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.*
import javax.crypto.*
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

data class Cfg(val name: String, val account: String, val bucket: String, val access: String, val secret: String)

/** Reads and writes the same R2 bucket, in the same format, as the knight-music admin page. */
object Library {
    var cfg: Cfg? = null
        private set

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
        dir = File(c.filesDir, "offline").apply { mkdirs() }
        val saved = prefs(c).getString("cfg", null) ?: return
        cfg = runCatching {
            val b = Base64.decode(saved, Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12))
            val j = JSONObject(String(cipher.doFinal(b, 12, b.size - 12)))
            Cfg(j.getString("n"), j.getString("a"), j.getString("b"), j.getString("k"), j.getString("s"))
        }.getOrNull()
    }

    fun connect(c: Context, next: Cfg) {
        val old = cfg
        cfg = next
        try { read() } catch (e: Exception) { cfg = old; throw e }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val json = JSONObject().put("n", next.name).put("a", next.account).put("b", next.bucket)
            .put("k", next.access).put("s", next.secret).toString()
        prefs(c).edit().putString("cfg",
            Base64.encodeToString(cipher.iv + cipher.doFinal(json.toByteArray()), Base64.NO_WRAP)).apply()
    }

    fun disconnect(c: Context) { cfg = null; prefs(c).edit().clear().apply(); dir.listFiles()?.forEach { it.delete() } }

    private class Reply(val code: Int, val body: String, val etag: String?)
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
    private fun hash(type: String, b: ByteArray) = hex(MessageDigest.getInstance(type).digest(b))
    private fun hmac(k: ByteArray, s: String) =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(k, "HmacSHA256")); doFinal(s.toByteArray()) }

    // AWS Signature V4, which R2 uses
    private fun s3(method: String, path: String, body: ByteArray? = null, headers: Map<String, String> = emptyMap(), into: File? = null): Reply {
        val c = cfg ?: error("Connect your bucket first")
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
        con.connectTimeout = 30000
        con.readTimeout = 60000
        con.setRequestProperty("Accept-Encoding", "identity")
        con.setRequestProperty("x-amz-content-sha256", "UNSIGNED-PAYLOAD")
        con.setRequestProperty("x-amz-date", now)
        con.setRequestProperty("Authorization",
            "AWS4-HMAC-SHA256 Credential=${c.access}/$scope, SignedHeaders=$signed, Signature=$signature")
        headers.forEach(con::setRequestProperty)
        if (body != null) {
            con.doOutput = true
            con.setFixedLengthStreamingMode(body.size)
            con.outputStream.use { it.write(body) }
        }
        val code = con.responseCode
        val text = if (code >= 400) "" else con.inputStream.use { input ->
            if (into == null) input.readBytes().decodeToString()
            else { into.outputStream().use { input.copyTo(it) }; "" }
        }
        if (into != null && con.contentLengthLong >= 0 && code < 400 && into.length() != con.contentLengthLong)
            throw IOException("Download cut off")
        if (code >= 400 && code != 404 && code != 412)
            throw IOException(if (code == 403) "R2 refused the keys" else "R2 error $code")
        if (code == 404 && method == "PUT") throw IOException("Bucket not found")
        return Reply(code, text, con.getHeaderField("ETag")?.removePrefix("W/"))
    }

    fun read(): Pair<JSONObject, String?> {
        val tag = s3("HEAD", "library.json").etag
        var r = s3("GET", "library.json")
        val missing = r.code == 404
        if (missing) r = s3("GET", "songs.json")
        val db = if (r.code == 404) JSONObject().put("version", 1) else JSONObject(r.body)
        if (!db.has("songs")) db.put("songs", JSONArray())
        if (!db.has("artistImages")) db.put("artistImages", JSONObject())
        local("library.json").writeText(db.toString())
        return db to if (missing) null else tag ?: r.etag
    }

    private fun list(db: JSONObject) = db.getJSONArray("songs").let { a -> (0 until a.length()).map { a.getJSONObject(it) } }
    fun songs() = list(read().first)

    private lateinit var dir: File
    fun local(path: String) = File(dir, path.replace('/', '_'))
    fun saved() = runCatching { list(JSONObject(local("library.json").readText())) }.getOrDefault(emptyList())

    /** Keeps every song on the phone. Removes only what a fresh list no longer has. */
    @Synchronized fun sync(say: (String) -> Unit) {
        val paths = songs().map { it.getString("file") }
        val keep = paths.map { local(it).name }.toSet() + "library.json"
        dir.listFiles()?.filter { it.name !in keep }?.forEach { it.delete() }
        paths.forEachIndexed { i, path ->
            val f = local(path)
            if (!f.exists()) {
                say("Saving songs ${i + 1}/${paths.size}")
                val part = File(dir, f.name + ".part")
                if (s3("GET", path, into = part).code == 200) part.renameTo(f) else part.delete()
            }
        }
    }

    /** Saves only if nobody else saved in between, otherwise reads again and retries. */
    private fun change(edit: (MutableList<JSONObject>) -> Unit): JSONObject {
        repeat(8) { attempt ->
            val (db, tag) = read()
            val a = db.getJSONArray("songs")
            val list = MutableList(a.length()) { a.getJSONObject(it) }
            edit(list)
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
                return db
            }
            Thread.sleep(300L * (attempt + 1))
        }
        throw IOException("Another admin is saving. Try again.")
    }

    private fun put(path: String, body: ByteArray, type: String) {
        s3("PUT", path, body, mapOf("Content-Type" to type, "Cache-Control" to "public, max-age=31536000, immutable"))
    }

    private fun square(f: File): ByteArray? {
        val b = BitmapFactory.decodeFile(f.path) ?: return null
        val side = minOf(b.width, b.height)
        val cut = Bitmap.createBitmap(b, (b.width - side) / 2, (b.height - side) / 2, side, side)
        val size = minOf(side, 600)
        return ByteArrayOutputStream().also {
            Bitmap.createScaledBitmap(cut, size, size, true).compress(Bitmap.CompressFormat.JPEG, 85, it)
        }.toByteArray()
    }

    private fun same(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    fun upload(audio: File, thumb: File?, info: JSONObject) {
        var title = info.optString("track").ifEmpty { info.optString("title", audio.nameWithoutExtension) }
            .replace(Regex("(?i)\\s*[(\\[][^)\\]]*(official|lyric|audio|video|visuali[sz]er)[^)\\]]*[)\\]]"), "").trim()
        var artist = info.optJSONArray("artists")?.optString(0).orEmpty().ifEmpty { info.optString("artist") }
        if (artist.isEmpty() && " - " in title) {
            artist = title.substringBefore(" - ")
            title = title.substringAfter(" - ")
        }
        if (artist.isEmpty()) artist = info.optString("uploader").removeSuffix(" - Topic").ifEmpty { "Unknown Artist" }
        val bytes = audio.readBytes()
        val id = hash("SHA-256", bytes).take(16)
        if (songs().any { it.optString("id") == id ||
                same(it.optString("title")) == same(title) && same(it.optString("artist")) == same(artist) })
            error("Already in the library")
        val file = "music/$id.${audio.extension}"
        put(file, bytes, "audio/mp4")
        val cover = thumb?.let { square(it) }?.let { c ->
            "covers/${hash("SHA-1", c).take(20)}.jpg".also { put(it, c, "image/jpeg") }
        }
        val song = JSONObject().put("id", id).put("title", title).put("artist", artist)
            .put("artists", JSONArray().put(artist)).put("credit", artist).put("album", info.optString("album"))
            .put("year", info.opt("release_year") ?: JSONObject.NULL).put("genre", "")
            .put("durationSec", info.optDouble("duration", 0.0)).put("size", bytes.size)
            .put("format", audio.extension).put("file", file).put("cover", cover ?: JSONObject.NULL)
            .put("addedAt", System.currentTimeMillis()).put("addedBy", cfg?.name.orEmpty())
        change { list -> if (list.none { it.optString("id") == id }) list.add(0, song) }
    }

    fun edit(id: String, title: String, artists: String) {
        val names = artists.split(",").map { it.trim() }.filter { it.isNotEmpty() }
        if (title.isBlank() || names.isEmpty()) return
        change { list -> list.find { it.optString("id") == id }?.put("title", title.trim())
            ?.put("artist", names[0])?.put("artists", JSONArray(names))?.put("credit", names.joinToString(", ")) }
    }

    fun delete(song: JSONObject) {
        val db = change { list -> list.removeAll { it.optString("id") == song.optString("id") } }
        val used = db.getJSONArray("songs").toString().replace("\\/", "/") +
            db.getJSONObject("artistImages").toString().replace("\\/", "/")
        for (name in listOf("file", "cover")) {
            val path = if (song.isNull(name)) "" else song.optString(name)
            if (path.isNotEmpty() && path !in used) s3("DELETE", path)
        }
    }
}
