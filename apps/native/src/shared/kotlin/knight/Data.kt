package knight

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

data class Config(
    val name: String = "", val account: String = "", val bucket: String = "",
    val accessKey: String = "", val secretKey: String = "", val publicUrl: String = "",
    val dlServer: String = "", val dlPassword: String = "",
) {
    val ready get() = listOf(account, bucket, accessKey, secretKey, publicUrl).all { it.isNotBlank() }
    fun json() = JSONObject().put("name", name).put("account", account).put("bucket", bucket).put("accessKey", accessKey)
        .put("secretKey", secretKey).put("publicUrl", publicUrl).put("dlServer", dlServer).put("dlPassword", dlPassword).toString()

    companion object {
        fun load(): Config = runCatching {
            val j = JSONObject(Platform.loadVault()!!)
            Config(j.optString("name"), j.optString("account"), j.optString("bucket"), j.optString("accessKey"),
                j.optString("secretKey"), j.optString("publicUrl"), j.optString("dlServer"), j.optString("dlPassword"))
        }.getOrDefault(Config())
    }
}

data class Song(
    val id: String, val title: String, val artists: List<String>, val album: String,
    val duration: Double, val size: Long, val file: String, val cover: String, val addedAt: Long,
    val addedBy: String, val genre: String, val genreBy: String = "",
) {
    val credit get() = artists.joinToString(", ")
}

data class Library(val songs: List<Song> = emptyList(), val artistImages: Map<String, String> = emptyMap())

fun nameKey(s: String) = java.text.Normalizer.normalize(s, java.text.Normalizer.Form.NFKD)
    .replace(Regex("\\p{M}+"), "").lowercase().replace(Regex("\\s+"), " ").trim()

fun splitArtists(s: String) = s.split(Regex("\\s*(?:;|,|/|×|\\s+feat\\.?\\s+|\\s+ft\\.?\\s+|\\s+x\\s+)\\s*", RegexOption.IGNORE_CASE))
    .map { it.trim() }.filter { it.isNotEmpty() }.distinctBy(::nameKey)


fun parseLibrary(text: String): Library {
    val j = JSONObject(text)
    val arr = j.optJSONArray("songs") ?: JSONArray()
    val songs = (0 until arr.length()).map { i ->
        val s = arr.getJSONObject(i)
        val a = s.optJSONArray("artists")
        val artists = if (a != null && a.length() > 0) (0 until a.length()).map { a.getString(it) } else listOf(s.str("artist"))
        Song(s.str("id"), s.str("title"), artists, s.str("album"), s.optDouble("durationSec", 0.0), s.optLong("size"),
            s.str("file"), s.str("cover"), s.optLong("addedAt"), s.str("addedBy"), s.str("category").ifEmpty { s.str("genre") }, s.str("catBy"))
    }
    val images = j.optJSONObject("artistImages") ?: JSONObject()
    return Library(songs.distinctBy { it.id }, images.keys().asSequence().associateWith { images.getString(it) })
}

private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }
fun sha(bytes: ByteArray, algorithm: String = "SHA-256") = hex(MessageDigest.getInstance(algorithm).digest(bytes))
private fun hmac(key: ByteArray, data: String) =
    Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data.toByteArray()) }
private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20").replace("*", "%2A").replace("%7E", "~")

val http: OkHttpClient = OkHttpClient.Builder().connectTimeout(20, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.MINUTES).writeTimeout(10, TimeUnit.MINUTES).build()

class R2Error(val code: Int, message: String) : IOException(message)
class Reply(val code: Int, val body: String, val etag: String?)

/** Cloudflare R2 through its S3 API. All functions block, so call them off the UI thread. */
class R2(private val cfg: Config) {
    private val host = "${cfg.account}.r2.cloudflarestorage.com"

    fun call(method: String, key: String, body: RequestBody? = null, headers: Map<String, String> = emptyMap(),
             query: Map<String, String> = emptyMap()): Reply {
        val now = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }.format(Date())
        val day = now.take(8)
        val path = "/" + enc(cfg.bucket) + if (key.isEmpty()) "" else "/" + key.split("/").joinToString("/", transform = ::enc)
        val q = query.toSortedMap().entries.joinToString("&") { "${enc(it.key)}=${enc(it.value)}" }
        val signed = (headers.mapKeys { it.key.lowercase() } +
            mapOf("host" to host, "x-amz-content-sha256" to "UNSIGNED-PAYLOAD", "x-amz-date" to now)).toSortedMap()
        val names = signed.keys.joinToString(";")
        val canonical = listOf(method, path, q, signed.entries.joinToString("") { "${it.key}:${it.value}\n" }, names, "UNSIGNED-PAYLOAD").joinToString("\n")
        val scope = "$day/auto/s3/aws4_request"
        var k = hmac("AWS4${cfg.secretKey}".toByteArray(), day)
        for (part in listOf("auto", "s3", "aws4_request")) k = hmac(k, part)
        val signature = hex(hmac(k, "AWS4-HMAC-SHA256\n$now\n$scope\n${sha(canonical.toByteArray())}"))

        val req = Request.Builder().url("https://$host$path" + if (q.isEmpty()) "" else "?$q")
        signed.filterKeys { it != "host" }.forEach { req.header(it.key, it.value) }
        req.header("Authorization", "AWS4-HMAC-SHA256 Credential=${cfg.accessKey}/$scope, SignedHeaders=$names, Signature=$signature")
        req.method(method, body ?: if (method == "PUT") ByteArray(0).toRequestBody() else null)
        http.newCall(req.build()).execute().use { r ->
            val text = if (method == "HEAD") "" else r.body?.string().orEmpty()
            if (!r.isSuccessful && !(r.code == 404 && (method == "GET" || method == "HEAD"))) {
                throw R2Error(r.code, if (r.code == 403) "R2 refused the request. Check the access keys." else "R2 error ${r.code}")
            }
            return Reply(r.code, text, r.header("etag")?.removePrefix("W/"))
        }
    }

    private fun json(text: String) = text.toByteArray().toRequestBody("application/json".toMediaTypeOrNull())
    fun putJson(key: String, text: String, extra: Map<String, String> = emptyMap()) =
        call("PUT", key, json(text), mapOf("cache-control" to "no-cache") + extra)

    fun put(key: String, file: File, type: String) =
        call("PUT", key, file.asRequestBody(type.toMediaTypeOrNull()), mapOf("cache-control" to "public, max-age=31536000, immutable"))

    /** The current list with its tag. An empty list only when R2 really has none. */
    fun read(): Pair<JSONObject, String?> {
        val tag = call("HEAD", "library.json").etag
        val r = call("GET", "library.json")
        if (r.code != 404) return JSONObject(r.body) to (tag ?: r.etag)
        val old = call("GET", "songs.json")
        return JSONObject(if (old.code == 404) """{"version":1,"songs":[],"artistImages":{}}""" else old.body) to null
    }

    /** Re-reads and re-applies the change if another admin saved at the same moment. */
    fun update(change: (JSONObject) -> Unit): String {
        repeat(8) { attempt ->
            val (db, tag) = read()
            if (!db.has("songs")) db.put("songs", JSONArray())
            if (!db.has("artistImages")) db.put("artistImages", JSONObject())
            change(db)
            db.put("updatedAt", System.currentTimeMillis())
            val text = db.toString()
            try {
                putJson("library.json", text, if (tag == null) mapOf("if-none-match" to "*") else mapOf("if-match" to tag))
                // Old phone apps read songs.json, unless switched off on the App updates page.
                runCatching {
                    val a = call("GET", "app.json")
                    if (a.code == 404 || JSONObject(a.body).optBoolean("legacy", true)) putJson("songs.json", text)
                }
                return text
            } catch (e: R2Error) {
                if (e.code != 412) throw e
                Thread.sleep(200L + attempt * 300)
            }
        }
        throw IOException("Another admin is saving right now. Try again in a moment.")
    }

    fun usedBytes(): Long {
        var total = 0L
        var token = ""
        do {
            val q = mutableMapOf("list-type" to "2", "max-keys" to "1000")
            if (token.isNotEmpty()) q["continuation-token"] = token
            val xml = call("GET", "", query = q).body
            Regex("<Size>(\\d+)</Size>").findAll(xml).forEach { total += it.groupValues[1].toLong() }
            token = Regex("<NextContinuationToken>(.*?)</NextContinuationToken>").find(xml)?.groupValues?.get(1).orEmpty()
        } while (token.isNotEmpty())
        return total
    }
}

/** Songs, covers and the list kept on the device, so everything plays with no internet. */
object Cache {
    private val dir by lazy { File(Platform.dataDir, "media").apply { mkdirs() } }
    private val list by lazy { File(Platform.dataDir, "library.json") }

    fun file(path: String) = File(dir, path.replace('/', '_'))
    fun has(path: String) = file(path).isFile

    fun saveList(text: String) = runCatching {
        val tmp = File(list.path + ".tmp")
        tmp.writeText(text)
        list.delete()
        tmp.renameTo(list)
    }
    fun rawList(): String? = runCatching { list.readText() }.getOrNull()
    fun savedList() = runCatching { parseLibrary(list.readText()) }.getOrDefault(Library())

    /** Returns the saved file, downloading it first if needed. A broken download is never kept. */
    fun get(publicUrl: String, path: String): File? {
        val target = file(path)
        if (target.isFile) return target
        return runCatching {
            val tmp = File.createTempFile("part", null, dir)
            try {
                http.newCall(Request.Builder().url("${publicUrl.trimEnd('/')}/$path").build()).execute().use { r ->
                    check(r.isSuccessful)
                    tmp.outputStream().use { out -> r.body!!.byteStream().copyTo(out) }
                }
                if (!tmp.renameTo(target)) check(target.isFile)
                target
            } finally { tmp.delete() }
        }.getOrNull()
    }

    fun prune(keep: Set<String>) {
        val names = keep.map { file(it).name }.toSet()
        dir.listFiles()?.filter { it.name !in names && !it.name.startsWith("part") }?.forEach { it.delete() }
    }

    /** Space used by saved songs (not covers). */
    fun songBytes() = dir.listFiles()?.filter { it.name.startsWith("music_") }?.sumOf { it.length() } ?: 0L
    fun songCount() = dir.listFiles()?.count { it.name.startsWith("music_") } ?: 0
    fun clearSongs() = dir.listFiles()?.filter { it.name.startsWith("music_") }?.forEach { it.delete() }

    fun clearParts() = dir.listFiles()?.filter { it.name.startsWith("part") }?.forEach { it.delete() }
    fun room() = dir.usableSpace > 1_000_000_000L
}
