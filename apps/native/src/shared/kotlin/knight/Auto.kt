package knight

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/** What the background automation needs from the app. */
interface Hub {
    fun songs(): List<JSONObject>
    fun change(edit: (MutableList<JSONObject>) -> Unit)
    fun imageKeys(): Set<String>
    fun addPictures(pictures: Map<String, ByteArray>): Int
    /** True while the person is uploading or downloading, so the automation stays out of the way. */
    fun busy(): Boolean
    fun changed()
}

/** Small remembered lists of "when did I last try this artist", kept in files. */
object Memo {
    private fun file(name: String) = File(Platform.dataDir, "memo-$name.json")

    fun read(name: String): MutableMap<String, Long> {
        val m = HashMap<String, Long>()
        runCatching {
            val j = JSONObject(file(name).readText())
            j.keys().forEach { m[it] = j.optLong(it) }
        }
        return m
    }

    fun write(name: String, m: Map<String, Long>) {
        val j = JSONObject()
        m.forEach { (k, v) -> j.put(k, v) }
        runCatching { file(name).writeText(j.toString()) }
    }

    fun forget(vararg names: String) = names.forEach { file(it).delete() }
}

/** Background jobs that run by themselves, like the automation on the web admin. */
object Auto {
    var status by mutableStateOf("")
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile private var running = false

    @Volatile private var last = 0L

    /** Runs at most every half hour by itself, so a failing lookup is not repeated every minute. */
    fun start(hub: Hub, force: Boolean = false) {
        if (running || (!force && System.currentTimeMillis() - last < 30 * 60_000L)) return
        running = true
        last = System.currentTimeMillis()
        scope.launch {
            try { Sorter.run(hub) { status = it }; Pictures.run(hub) { status = it } }
            catch (e: Exception) { status = "Automatic sorting stopped: ${e.message}" }
            finally { running = false }
        }
    }

    fun again(hub: Hub) {
        Sorter.forget()
        Pictures.forget()
        start(hub, force = true)
    }
}

/**
 * Sorts songs that have no genre, one artist at a time, and saves as it goes.
 * Asks Wikipedia, Wikidata, MusicBrainz, TheAudioDB and Deezer. Only sets a genre it actually found.
 * This is the web admin's sorter.js.
 */
object Sorter {
    private const val AGAIN = 14L * 24 * 3600 * 1000
    private val kenyans = ConcurrentHashMap.newKeySet<String>()
    private val MUSIC = Regex("singer|rapper|musician|band\\b|music|vocalist|songwriter|record producer|\\bdj\\b|deejay|recording artist|choir", RegexOption.IGNORE_CASE)
    private val WORDS = listOf(
        Regex("gengetone|\\bgenge\\b", RegexOption.IGNORE_CASE) to "Gengetone",
        Regex("bongo flava|bongo fleva", RegexOption.IGNORE_CASE) to "Bongo",
        Regex("gospel|christian music|worship", RegexOption.IGNORE_CASE) to "Gospel",
        Regex("amapiano", RegexOption.IGNORE_CASE) to "Amapiano",
        Regex("\\bdrill\\b", RegexOption.IGNORE_CASE) to "Drill",
        Regex("dancehall", RegexOption.IGNORE_CASE) to "Dancehall",
        Regex("reggae", RegexOption.IGNORE_CASE) to "Reggae",
        Regex("afrobeats?|afro-?pop|afro-?fusion", RegexOption.IGNORE_CASE) to "Afrobeats",
        Regex("hip[ -]?hop|rapper|\\brap\\b|drill music", RegexOption.IGNORE_CASE) to "Hip hop",
        Regex("r&b|rhythm and blues|\\bsoul\\b", RegexOption.IGNORE_CASE) to "R&B",
        Regex("\\brock band|rock music|\\brock\\b", RegexOption.IGNORE_CASE) to "Rock",
        Regex("\\bpop\\b", RegexOption.IGNORE_CASE) to "Pop")
    private val DEEZER = mapOf(116 to "Hip hop", 132 to "Pop", 144 to "Reggae", 152 to "Rock", 165 to "R&B", 169 to "R&B", 186 to "Gospel", 2 to "Afrobeats")
    private val BROAD = setOf("Hip hop", "Afrobeats", "Pop", "R&B", "Dancehall", "Reggae", "Bongo", "Rock", "Other")

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    private fun getJson(url: String): JSONObject {
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 12000
        con.readTimeout = 12000
        con.setRequestProperty("User-Agent", "KnightAdmin/3.0 (knight-music admin app)")
        try {
            if (con.responseCode !in 200..299) throw IOException("${con.responseCode}")
            return JSONObject(con.inputStream.use { it.readBytes().decodeToString() })
        } finally { con.disconnect() }
    }

    private fun top(list: List<String>): String =
        list.filter { it.isNotEmpty() }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()

    private fun useful(g: String) = if (g == "Other") "" else g

    private fun fromWikipedia(name: String): String {
        val d = getJson("https://en.wikipedia.org/w/api.php?action=query&format=json&generator=search&gsrsearch=${enc("$name musician")}&gsrlimit=5&prop=extracts&exintro=1&explaintext=1&exlimit=5")
        val pages = d.optJSONObject("query")?.optJSONObject("pages") ?: return ""
        val k = Names.key(name)
        val page = pages.keys().asSequence().map { pages.getJSONObject(it) }.sortedBy { it.optInt("index") }.firstOrNull { p ->
            val t = Names.key(p.optString("title"))
            (t == k || t.startsWith("$k (") || t.startsWith("$k(")) && MUSIC.containsMatchIn(p.optString("extract"))
        } ?: return ""
        val extract = page.optString("extract")
        if (Regex("kenyan", RegexOption.IGNORE_CASE).containsMatchIn(extract.take(300))) kenyans.add(k)
        val text = extract.take(600)
        return WORDS.map { (re, g) -> (re.find(text)?.range?.first ?: -1) to g }
            .filter { it.first >= 0 }.minByOrNull { it.first }?.second.orEmpty()
    }

    private fun fromWikidata(name: String): String {
        val base = "https://www.wikidata.org/w/api.php?format=json"
        val found = getJson("$base&action=wbsearchentities&language=en&type=item&limit=5&search=${enc(name)}")
        val arr = found.optJSONArray("search") ?: return ""
        val hit = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull {
            Names.key(it.optString("label")) == Names.key(name) && MUSIC.containsMatchIn(it.optString("description"))
        } ?: return ""
        val id = hit.getString("id")
        val d = getJson("$base&action=wbgetentities&props=claims&ids=$id")
        val claims = d.optJSONObject("entities")?.optJSONObject(id)?.optJSONObject("claims")?.optJSONArray("P136") ?: return ""
        val ids = (0 until claims.length()).mapNotNull {
            claims.getJSONObject(it).optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optJSONObject("value")
                ?.optString("id")?.takeIf { s -> s.isNotEmpty() }
        }.take(6)
        if (ids.isEmpty()) return ""
        val l = getJson("$base&action=wbgetentities&props=labels&languages=en&ids=${enc(ids.joinToString("|"))}")
        return top(ids.map { gid ->
            useful(Genres.map(l.optJSONObject("entities")?.optJSONObject(gid)?.optJSONObject("labels")?.optJSONObject("en")?.optString("value")))
        })
    }

    private fun fromMusicBrainz(name: String): String {
        val q = "artist:\"${name.replace(Regex("[\"\\\\]"), " ")}\""
        val d = getJson("https://musicbrainz.org/ws/2/artist/?fmt=json&limit=3&query=${enc(q)}")
        val arr = d.optJSONArray("artists") ?: return ""
        val hit = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { Names.key(it.optString("name")) == Names.key(name) } ?: return ""
        if (hit.optString("country") == "KE") kenyans.add(Names.key(name))
        val tags = hit.optJSONArray("tags") ?: return ""
        val sorted = (0 until tags.length()).map { tags.getJSONObject(it) }.sortedByDescending { it.optInt("count") }
        return top(sorted.map { useful(Genres.map(it.optString("name"))) })
    }

    private fun fromAudioDb(name: String): String {
        val d = getJson("https://www.theaudiodb.com/api/v1/json/123/search.php?s=${enc(name)}")
        val arr = d.optJSONArray("artists") ?: return ""
        val a = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { Names.key(it.optString("strArtist")) == Names.key(name) } ?: return ""
        return useful(Genres.map(a.optString("strGenre"))).ifEmpty { useful(Genres.map(a.optString("strStyle"))) }
    }

    private fun fromDeezer(name: String): String {
        val d = getJson("https://api.deezer.com/search/artist?limit=10&q=${enc(name)}")
        if (d.has("error")) throw IOException("Deezer is busy")
        val arr = d.optJSONArray("data") ?: return ""
        val hit = (0 until arr.length()).map { arr.getJSONObject(it) }.firstOrNull { Names.key(it.optString("name")) == Names.key(name) } ?: return ""
        val albums = getJson("https://api.deezer.com/artist/${hit.optLong("id")}/albums?limit=50").optJSONArray("data") ?: return ""
        return top((0 until albums.length()).map { DEEZER[albums.getJSONObject(it).optInt("genre_id")].orEmpty() })
    }

    // Written descriptions say the most; "African Music" or "Pop" from a shop catalogue says the least.
    private val SOURCES: List<Pair<(String) -> String, Double>> = listOf(
        ::fromWikipedia to 3.0, ::fromWikidata to 2.5, ::fromMusicBrainz to 2.5, ::fromAudioDb to 2.0, ::fromDeezer to 1.5)

    private class Found(val genre: String, val answered: Int)

    /** Asks every source at once and takes the genre with the most support. */
    private suspend fun lookUp(name: String): Found = coroutineScope {
        val results = SOURCES.map { (ask, _) -> async { runCatching { ask(name) } } }.map { it.await() }
        val votes = HashMap<String, Double>()
        results.forEachIndexed { i, r ->
            val g = r.getOrNull().orEmpty()
            if (g.isNotEmpty()) votes[g] = (votes[g] ?: 0.0) + SOURCES[i].second * (if (g == "Pop" || g == "Afrobeats") 0.6 else 1.0)
        }
        var genre = votes.maxByOrNull { it.value }?.key.orEmpty()
        if (kenyans.contains(Names.key(name)) && genre !in listOf("Gospel", "Drill", "Gengetone")) genre = "Kenyan Pop"
        Found(genre, results.count { it.isSuccess })
    }

    private fun readMap(name: String) = Memo.read(name)
    private fun writeMap(name: String, m: Map<String, Long>) = Memo.write(name, m)
    fun forget() = Memo.forget("tried", "checked")

    private fun broad(s: JSONObject) = s.str("catBy") != "admin" && s.str("category") in BROAD

    suspend fun run(hub: Hub, show: (String) -> Unit) {
        // Kenyan styles and love songs need no lookup: fix those first, including ones filed under a broad genre.
        val relabel = { s: JSONObject -> s.str("catBy") != "admin" && Genres.local(s).isNotEmpty() && s.str("category") != Genres.local(s) }
        val wrong = hub.songs().count(relabel)
        if (wrong > 0) {
            show("Moving $wrong song${if (wrong == 1) "" else "s"} to Kenyan genres and love songs…")
            hub.change { list -> for (s in list) if (relabel(s)) s.put("category", Genres.local(s)) }
            hub.changed()
        }

        val tried = readMap("tried")
        val checked = readMap("checked")
        val now = System.currentTimeMillis()
        val todo = LinkedHashMap<String, String>()
        for (s in hub.songs()) {
            val blank = Genres.of(s).isEmpty()
            if (!blank && !broad(s)) continue
            val a = Names.artistsOf(s).firstOrNull().orEmpty()
            val k = Names.key(a)
            val recent = tried[k]?.let { now - it < AGAIN } ?: false
            if (k.isNotEmpty() && k != "unknown artist" && !recent && (blank || checked[k] == null)) todo.putIfAbsent(k, a)
        }
        if (todo.isEmpty()) {
            if (wrong > 0) { show("Genres sorted."); delay(8000) }
            show("")
            return
        }

        val found = LinkedHashMap<String, String>()
        var i = 0
        var sorted = 0
        var netFails = 0
        suspend fun flush() {
            if (found.isEmpty()) return
            val batch = LinkedHashMap(found)
            hub.change { list ->
                for (s in list) {
                    val k = Names.key(Names.artistsOf(s).firstOrNull().orEmpty())
                    val g = batch[k] ?: continue
                    if (s.str("catBy") == "admin") continue
                    if (kenyans.contains(k)) {
                        s.put("kenyan", true)
                        if (s.str("category") != "Gospel" && g != "Gospel") {
                            val l = Genres.local(JSONObject(s.toString()).put("category", g))
                            s.put("category", l.ifEmpty { g })
                            continue
                        }
                    }
                    if (Genres.of(s).isEmpty() || (broad(s) && g in listOf("Kenyan Pop", "Drill", "Gengetone"))) s.put("category", g)
                }
            }
            batch.keys.forEach { found.remove(it) }
            sorted += batch.size
            hub.changed()
        }

        for ((k, name) in todo) {
            // Wait while songs are being downloaded or added, so the sorter never competes with them.
            while (hub.busy()) delay(5000)
            i++
            show("Sorting genres: $i of ${todo.size} artists · $name")
            val r = lookUp(name)
            if (r.answered >= 3) { checked[k] = 1; writeMap("checked", checked) }
            if (r.genre.isNotEmpty()) {
                found[k] = r.genre
                netFails = 0
                show("Sorting genres: $i of ${todo.size} · $name → ${r.genre}")
            } else if (r.answered >= 3) {
                tried[k] = now; writeMap("tried", tried); netFails = 0
            } else if (r.answered == 0 && ++netFails >= 8) {
                show("Genre sorting paused: the music sites are not answering. It will try again next time.")
                break
            }
            if (found.size >= 5) flush()
            delay(1200) // MusicBrainz asks for no more than one request a second
        }
        flush()
        if (netFails < 8) {
            show("Genres sorted for $sorted artist${if (sorted == 1) "" else "s"}.")
            delay(15000)
            show("")
        }
    }
}

/**
 * Finds a picture for every artist that has none: Deezer first (exact name match), Wikipedia as a backup.
 * This is the web admin's finder.js. The web page lets you tick each guess; here only sure matches are saved
 * (an exact name on Deezer, or a Wikipedia page with exactly that title), so nothing doubtful is added.
 */
object Pictures {
    private const val AGAIN = 14L * 24 * 3600 * 1000

    private class Hit(val url: String)

    private fun fromDeezer(name: String): Hit? {
        val data = Online.json("https://api.deezer.com/search/artist?q=${Online.enc(name)}&limit=10").optJSONArray("data") ?: return null
        val k = Names.key(name)
        for (i in 0 until data.length()) {
            val a = data.optJSONObject(i) ?: continue
            val pic = a.str("picture_xl")
            if (Names.key(a.str("name")) == k && pic.isNotEmpty() && !pic.contains("/artist//")) return Hit(pic)
        }
        return null
    }

    private fun fromWikipedia(name: String): Hit? {
        val u = "https://en.wikipedia.org/w/api.php?action=query&format=json&generator=search" +
            "&gsrsearch=${Online.enc("$name musician")}&gsrlimit=4&prop=pageimages&piprop=thumbnail&pithumbsize=600&pilimit=4"
        val pages = Online.json(u).optJSONObject("query")?.optJSONObject("pages") ?: return null
        val best = pages.keys().asSequence().mapNotNull { pages.optJSONObject(it) }
            .filter { it.optJSONObject("thumbnail") != null }.minByOrNull { it.optInt("index", 99) } ?: return null
        val k = Names.key(name)
        val t = Names.key(best.str("title"))
        // Only a page that is exactly the artist is trusted.
        if (t != k && !t.startsWith("$k (")) return null
        return Hit(best.getJSONObject("thumbnail").str("source"))
    }

    /** A square 600px picture for the artist, or null when none was found with certainty. */
    private fun find(name: String): ByteArray? {
        for (source in listOf(::fromDeezer, ::fromWikipedia)) {
            val hit = try { source(name) } catch (e: Exception) { null } ?: continue
            val raw = Online.bytes(hit.url) ?: continue
            Platform.shrink(raw)?.let { return it }
        }
        return null
    }

    fun forget() = Memo.forget("pictures")

    suspend fun run(hub: Hub, show: (String) -> Unit) {
        val tried = Memo.read("pictures")
        val have = hub.imageKeys()
        val now = System.currentTimeMillis()
        val todo = LinkedHashMap<String, String>()
        for (s in hub.songs()) for (n in Names.artistsOf(s)) {
            val k = Names.key(n)
            if (k.isEmpty() || k == "unknown artist" || k in have) continue
            if (tried[k]?.let { now - it < AGAIN } == true) continue
            todo.putIfAbsent(k, n)
        }
        if (todo.isEmpty()) return

        val found = LinkedHashMap<String, ByteArray>()
        var saved = 0
        var i = 0
        fun flush() {
            if (found.isEmpty()) return
            val batch = LinkedHashMap(found)
            saved += hub.addPictures(batch)
            batch.keys.forEach { found.remove(it) }
        }
        for ((k, name) in todo) {
            // Same rule as the genre sorter: stay out of the way of downloads and uploads.
            while (hub.busy()) delay(5000)
            i++
            show("Finding artist pictures: $i of ${todo.size} · $name")
            val pic = find(name)
            if (pic != null) found[k] = pic
            else { tried[k] = now; Memo.write("pictures", tried) }
            if (found.size >= 8) flush()
            delay(400)
        }
        flush()
        show("Artist pictures added: $saved")
        delay(10000)
        show("")
    }
}
