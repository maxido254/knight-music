package com.knight.get

import org.json.JSONObject
import java.text.Normalizer
import java.util.concurrent.ConcurrentHashMap

/** Text from a JSON field. A missing or null value gives "", never the word "null". */
fun JSONObject.str(name: String): String = if (isNull(name)) "" else optString(name)

/** The same name cleaning as the web admin (namer.js and dupes.js), so both make the same titles and artists. */
object Names {
    private const val STRONG = "official|video|audio|lyrics?|visuali[sz]er|hd|hq|uhd|4k|8k|\\d{3,4}p|h\\.?26[45]|x26[45]|mp3|mp4|m4a|wav|flac|vevo|hd video|full hd"
    private const val WEAK = "music|full|explicit|clean|new|version|song|out now|premiere|official"
    private const val TOKEN = "(?:$STRONG|$WEAK)"
    private const val FEAT = "(?:feat\\.?|ft\\.?|featuring|ft)"
    private val I = RegexOption.IGNORE_CASE

    private val RUN = Regex("(?<![\\p{L}\\p{N}])$TOKEN(?:[\\s.,|/\\-]+$TOKEN)*(?![\\p{L}\\p{N}])", I)
    private val STRONG_RE = Regex("^(?:$STRONG)$", I)
    private val TOKEN_SPLIT = Regex("[\\s.,|/\\-]+")
    private val BRACKETS = Regex("[(\\[{]([^)\\]}]*)[)\\]}]")
    private val SPACES = Regex("\\s+")
    private val MARKS = Regex("\\p{Mn}+")
    private val CONTROL = Regex("[\\u0000-\\u001f]")

    fun sp(s: String) = s.replace(SPACES, " ").trim()

    fun clean(s: String?, n: Int = 200) = sp((s ?: "").replace(CONTROL, " ")).take(n)

    /** The spelling-proof form of a name, used to tell whether two names are the same. */
    fun key(s: String?): String =
        Normalizer.normalize(s ?: "", Normalizer.Form.NFKD).replace(MARKS, "").lowercase().replace(SPACES, " ").trim()

    private fun plain(s: String?): String =
        Normalizer.normalize(s ?: "", Normalizer.Form.NFKD).replace(MARKS, "").lowercase()
            .replace("&", " and ").replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim()

    private fun stripNoise(s: String): Pair<String, Boolean> {
        var removed = false
        val out = RUN.replace(s) { m ->
            val tokens = m.value.split(TOKEN_SPLIT).filter { it.isNotEmpty() }
            if (tokens.any { STRONG_RE.matches(it) }) { removed = true; " " } else m.value
        }
        return out to removed
    }

    private fun titleCase(s: String): String {
        val letters = s.replace(Regex("[^\\p{L}]"), "")
        if (letters.isEmpty()) return s
        if (letters == letters.lowercase() || letters == letters.uppercase())
            return Regex("(^|[\\s(\\[\\-/&])(\\p{L})").replace(s.lowercase()) { it.groupValues[1] + it.groupValues[2].uppercase() }
        return s
    }

    /** Removes "(Official Video)", "[720p]", "h264", ids and so on. */
    fun cleanTitle(raw: String?): String {
        var s = (raw ?: "").replace(CONTROL, " ").replace("&amp;", "&", ignoreCase = true)
        s = BRACKETS.replace(s) { m ->
            val t = m.groupValues[1].trim()
            when {
                t.isEmpty() -> " "
                Regex("^\\d{1,3}$").matches(t) -> " "
                Regex("^[A-Za-z0-9_-]{11}$").matches(t) && t.any { it.isDigit() } && t.any { it.isLetter() } -> " "
                else -> {
                    val left = stripNoise(" $t ").first.replace(Regex("[\\s.,|/\\-\\d]+"), "")
                    if (left.isEmpty() && t.any { it.isLetter() }) " " else m.value
                }
            }
        }
        val r = stripNoise(s)
        s = r.first
        if (r.second) s = s.replace(Regex("[\\s_\\-]+\\d{4,}\\s*$"), " ")
        s = s.replace(Regex("\\(\\s*\\)|\\[\\s*\\]"), " ")
        s = s.replace(Regex("\\s+[-\u2013\u2014]\\s*topic$", I), "").replace(Regex("\\s+-\\s*$"), "").replace(Regex("^\\s*-\\s+"), "")
        s = s.replace(Regex("[\\s|,\\-\u2013\u2014_.]+$"), "").replace(Regex("^[\\s|,_]+"), "")
        return sp(s)
    }

    private val NAME_SPLIT = Regex("\\s*(?:&|,|;|\\+|/|\\s+and\\s+|\\s+x\\s+|\u00d7|\\s+with\\s+)\\s*", I)

    fun splitNames(str: String): List<String> = sp(str).split(NAME_SPLIT).map { sp(it) }.filter { it.isNotEmpty() }

    /** "Title ft. A & B" or "Title (feat. A)" gives the title and the guests. */
    fun splitFeat(str: String): Pair<String, List<String>> {
        var s = sp(str)
        var feat = emptyList<String>()
        val par = Regex("\\s*[(\\[]\\s*$FEAT\\s+([^)\\]]+)[)\\]]", I)
        val m = par.find(s)
        if (m != null) {
            feat = splitNames(m.groupValues[1])
            s = sp(s.replace(par, " "))
        } else {
            val m2 = Regex("\\s+$FEAT\\s+(.+)$", I).find(s)
            if (m2 != null) {
                feat = splitNames(m2.groupValues[1])
                s = sp(s.substring(0, m2.range.first))
            }
        }
        return s to feat
    }

    private fun tidyArtist(a: String) =
        sp(a.replace(Regex("\\s*-\\s*topic$", I), "").replace(Regex("vevo$", I), "").replace(Regex("\\s*\\(official\\)$", I), ""))

    class Parsed(val title: String, val artists: List<String>, val hasArtist: Boolean, val feat: List<String>)

    /** Reads a title like "Nyashinski - Hello (Official Video)". */
    fun parseFilename(name: String): Parsed {
        var base = name.replace(Regex("\\.(mp3|m4a|aac|wav|flac|ogg|opus|wma|mp4|mkv|webm|mov|avi|3gp)$", I), "")
        base = base.replace('_', ' ').replace(Regex("(^|\\s)amp(\\s|$)", I), "\$1&\$2")
        base = base.replace(Regex("^\\s*\\d{1,3}\\s*[-.)]\\s+"), "")
        base = cleanTitle(base)
        var artistPart = ""
        var titlePart = base
        val m = Regex("^(.+?)\\s+[-\u2013\u2014]\\s+(.+)$").find(base)
        if (m != null) {
            artistPart = tidyArtist(m.groupValues[1])
            titlePart = m.groupValues[2]
        }
        val f = splitFeat(titlePart)
        val fa = if (artistPart.isNotEmpty()) splitFeat(artistPart) else ("" to emptyList())
        val artists = mutableListOf<String>()
        fun add(n: String) {
            val t = tidyArtist(n)
            if (t.isNotEmpty() && artists.none { it.equals(t, ignoreCase = true) }) artists.add(t)
        }
        if (artistPart.isNotEmpty()) splitNames(fa.first).forEach(::add)
        fa.second.forEach(::add)
        f.second.forEach(::add)
        return Parsed(
            titleCase(f.first.ifEmpty { titlePart }), artists.map { titleCase(it) },
            artistPart.isNotEmpty(), (fa.second + f.second).map { titleCase(it) })
    }

    private val CREDIT = Regex("\\s*(?:;|/|\\s+feat\\.?\\s+|\\s+ft\\.?\\s+|\\s+featuring\\s+|\\s+x\\s+|\u00d7)\\s*", I)
    private val CREDIT_COMMA = Regex("\\s*(?:;|/|,|\\s+feat\\.?\\s+|\\s+ft\\.?\\s+|\\s+featuring\\s+|\\s+x\\s+|\u00d7)\\s*", I)

    /** "A feat. B", "A x B", "A; B" gives A and B. Commas only split when the person typed the list. */
    fun parseCredit(str: String, comma: Boolean = false): List<String> {
        val text = clean(str).replace(Regex("[(\\[]\\s*(feat\\.?|ft\\.?|featuring)\\s+", I), " feat. ").replace(Regex("[)\\]]\\s*$"), "")
        val out = mutableListOf<String>()
        val seen = HashSet<String>()
        for (part in text.split(if (comma) CREDIT_COMMA else CREDIT)) {
            val n = clean(part)
            if (n.isNotEmpty() && seen.add(key(n))) out.add(n)
        }
        return out
    }

    fun artistsOf(s: JSONObject): List<String> {
        val a = s.optJSONArray("artists")
        val list = if (a != null) (0 until a.length()).map { a.optString(it) }.filter { it.isNotEmpty() } else emptyList()
        return list.ifEmpty { listOf(s.str("artist")) }
    }

    /** Uses the spelling already in the library, so "burna boy" and "Burna Boy" are one artist. */
    fun canon(names: List<String>, known: List<JSONObject>): List<String> {
        val spell = HashMap<String, String>()
        for (s in known) for (n in artistsOf(s)) spell.putIfAbsent(key(n), n)
        val out = mutableListOf<String>()
        val seen = HashSet<String>()
        for (n in names) {
            val k = key(n)
            if (k.isEmpty() || !seen.add(k)) continue
            out.add(spell[k] ?: n)
        }
        return out.ifEmpty { listOf("Unknown Artist") }
    }

    class Meta(val title: String, val artists: List<String>)

    /** The title and artists of a download, from yt-dlp's tags first and the video title second. */
    fun fromInfo(info: JSONObject, fallback: String, ask: (String) -> Pair<String, String>? = { null }): Meta {
        val guess = parseFilename(info.str("title").ifEmpty { fallback })
        var title = cleanTitle(info.str("track")).ifEmpty { guess.title }.ifEmpty { cleanTitle(fallback) }.ifEmpty { fallback }
        val names = mutableListOf<String>()
        fun add(n: String) {
            for (p in parseCredit(n)) if (names.none { key(it) == key(p) }) names.add(p)
        }
        info.optJSONArray("artists")?.let { a -> for (i in 0 until a.length()) add(a.optString(i)) }
        if (names.isEmpty()) add(info.str("artist"))
        if (names.isNotEmpty()) guess.feat.forEach(::add)
        else if (guess.hasArtist) guess.artists.forEach(::add)
        else {
            // The name does not say who sings it ("ckay love nwantiti remix"): ask the music catalogue who starts it.
            val hit = ask(guess.title)
            if (hit != null) { add(hit.first); title = hit.second; guess.feat.forEach(::add) }
            else add(tidyArtist(info.str("uploader")))
        }
        if (names.isEmpty()) names.add("Unknown Artist")
        return Meta(title, names)
    }

    /** Picks the catalogue artist whose name starts [text], and gives that artist and the rest as the title. */
    fun splitWithCatalogue(text: String, artistNames: List<String>): Pair<String, String>? {
        val t = key(text)
        var best: String? = null
        for (raw in artistNames) {
            val first = splitNames(raw.replace(Regex("\\s+$FEAT\\s+.*$", I), "")).firstOrNull() ?: continue
            val k = key(first)
            if (k.length >= 2 && t.startsWith("$k ") && (best == null || k.length > key(best).length)) best = first
        }
        val artist = best ?: return null
        val rest = sp(text.drop(artist.length).replace(Regex("^[\\s\\-\u2013\u2014:]+"), ""))
        return if (rest.isNotEmpty()) artist to rest else null
    }

    private val memo = ConcurrentHashMap<String, String>()

    /** Empty when there is too little to compare. Remixes and live versions keep their own name. */
    fun songKey(title: String, artist: String): String {
        val memoKey = "$title\u0000$artist"
        memo[memoKey]?.let { return it }
        val a = plain(artist)
        var result = ""
        if (a.isNotEmpty() && a != "unknown artist") {
            var t = title.replace(Regex("[(\\[]\\s*(feat|ft|featuring)\\b[^)\\]]*[)\\]]", I), " ")
                .replace(Regex("\\s(feat\\.?|ft\\.?|featuring)\\s.*$", I), "")
            t = plain(cleanTitle(t))
            if (t.startsWith("$a ")) t = t.substring(a.length + 1)
            if (t.isNotEmpty()) result = "$a|$t"
        }
        if (memo.size > 50_000) memo.clear()
        memo[memoKey] = result
        return result
    }

    fun songKey(s: JSONObject): String = songKey(s.str("title"), artistsOf(s).firstOrNull().orEmpty())
}

/** The same song saved twice is rarely the same file, so songs are matched on artist and name. */
object Dupes {
    /** Groups of matching songs. The first of each group is the one to keep: the earliest added. */
    fun groups(songs: List<JSONObject>): List<List<JSONObject>> {
        val map = LinkedHashMap<String, MutableList<JSONObject>>()
        for (s in songs) {
            val k = Names.songKey(s)
            if (k.isNotEmpty()) map.getOrPut(k) { mutableListOf() }.add(s)
        }
        return map.values.filter { it.size > 1 }.map { g -> g.sortedBy { it.optLong("addedAt") } }
    }
}
