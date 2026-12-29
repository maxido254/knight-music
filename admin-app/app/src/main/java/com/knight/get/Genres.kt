package com.knight.get

import org.json.JSONObject
import java.text.Normalizer

/** The same genre rules as the web admin (genres.js). */
object Genres {
    val ALL = listOf(
        "Gospel", "Afrobeats", "Amapiano", "Hip hop", "R&B", "Pop", "Reggae", "Dancehall", "Bongo",
        "Gengetone", "Drill", "Kenyan Pop", "Love songs", "Rock", "Other")

    private val gospelTag = Regex("gospel|christian|worship|praise|hymn|spiritual|inspirational|church")
    private val gospelWords = Regex("\\b(jesus|yesu|mungu|worship|praise|hallelujah|halleluyah|hosanna|jehovah|yahweh|christ|gospel)\\b")
    private val loveWords = Regex("\\b(love|loves|loved|lover|lovers|loving|mapenzi|penzi|upendo|nakupenda|moyo|valentine|sweetheart)\\b")
    private val drillWord = Regex("\\bdrill\\b")
    private val gengeWord = Regex("\\bgengetone\\b")

    private fun strip(n: String?): String =
        Normalizer.normalize(n ?: "", Normalizer.Form.NFKD).replace(Regex("\\p{Mn}+"), "").lowercase().replace(Regex("\\s+"), "")

    private fun table(vararg groups: Pair<String, List<String>>): Map<String, String> {
        val m = HashMap<String, String>()
        for ((genre, names) in groups) for (n in names) m[strip(n)] = genre
        return m
    }

    private val KNOWN = table(
        "Dancehall" to listOf("Vybz Kartel", "Masicka", "Masick", "Busy Signal", "Christopher Martin", "Eschoninco", "Demarco", "Konshens", "Shenseea", "Alaine", "Jada Kingdom", "Rickman"),
        "Hip hop" to listOf("Drake", "Chris Brown", "Migos", "Mifos", "Offset", "Takeoff", "Quavo", "Future"),
        "Gengetone" to listOf("Spoiler 4t3", "YBW Smith", "Ethic", "Ethic Entertainment", "Ochungulo", "Ochungulo Family", "Father Moh", "Ranz Cooby"),
        "Reggae" to listOf("Chronixx"))

    private val LOCAL = table(
        "Drill" to listOf("Buruklyn Boyz", "Wakadinali", "Scar Mkadinali"),
        "Gengetone" to listOf(
            "Sailors", "Sailors Gang", "Sailors 254", "Boondocks Gang", "Rico Gang", "Zzero Sufuri", "Mbogi Genje", "Ssaru", "Gwaash",
            "Spoiler 4t3", "YBW Smith", "Ethic", "Ethic Entertainment", "Ochungulo", "Ochungulo Family", "Father Moh", "Ranz Cooby",
            "Mejja", "Jua Cali", "Nonini", "Trio Mio", "Exray", "Exray Taniua"),
        "Kenyan Pop" to listOf(
            "Sauti Sol", "Bensoul", "Nyashinski", "Otile Brown", "Nadia Mukami", "Bahati", "Willy Paul", "Arrow Bwoy", "Masauti", "Savara",
            "Bien", "Chimano", "Jovial", "Nviiri", "Nviiri the Storyteller", "Tanasha Donna", "Nikita Kering", "Fena Gitu", "Akothee",
            "Kapitani", "Kapitan", "Khaligraph Jones", "Octopizzo", "King Kaka", "Nameless", "Kristoff", "Timmy Tdat", "Femi One", "Breeder LW",
            "Iyanii", "Watendawili", "Susumila", "Kelechi Africana", "Brown Mauzo", "Stivo Simple Boy", "Vivian", "Elani", "Lil Maina"))

    /** A Kenyan style or love song, from the artist or the title. Empty when neither says so. */
    fun local(s: JSONObject): String {
        val title = s.str("title").lowercase()
        val cat = s.str("category")
        if (cat == "Gospel" || gospelWords.containsMatchIn(title) || gospelTag.containsMatchIn(s.str("genre").lowercase())) return ""
        val names = listOf(s.str("artist")) + Names.artistsOf(s)
        val mine = names.map { LOCAL[strip(it)] }.firstOrNull { it == "Drill" || it == "Gengetone" }
        val lead = Names.artistsOf(s).firstOrNull() ?: s.str("artist")
        val kenyan = s.optBoolean("kenyan") || LOCAL.containsKey(strip(lead))
        if (mine == "Drill" || drillWord.containsMatchIn(title)) return "Drill"
        if (mine == "Gengetone" || gengeWord.containsMatchIn(title)) return "Gengetone"
        if (cat == "Drill" || cat == "Gengetone") return cat
        if (loveWords.containsMatchIn(title)) return "Love songs"
        return if (kenyan) "Kenyan Pop" else ""
    }

    /** The genre to show for a song. Empty when nobody knows yet. */
    fun of(s: JSONObject): String {
        val cat = s.str("category")
        if (s.str("catBy") == "admin" && cat.isNotEmpty()) return cat
        val l = local(s)
        if (l.isNotEmpty()) return l
        if (cat.isNotEmpty()) return cat
        for (a in listOf(s.str("artist")) + Names.artistsOf(s)) KNOWN[strip(a)]?.let { return it }
        val tag = s.str("genre").lowercase()
        if (gospelTag.containsMatchIn(tag) || gospelWords.containsMatchIn("${s.str("title")} ${s.str("album")}".lowercase())) return "Gospel"
        if (tag.isBlank()) return ""
        return when {
            tag.contains("afro") -> "Afrobeats"
            tag.contains("amapiano") -> "Amapiano"
            tag.contains("drill") -> "Drill"
            tag.contains("hip") || tag.contains("rap") -> "Hip hop"
            Regex("r&b|rnb|soul").containsMatchIn(tag) -> "R&B"
            tag.contains("dancehall") -> "Dancehall"
            tag.contains("reggae") -> "Reggae"
            tag.contains("bongo") -> "Bongo"
            tag.contains("genge") -> "Gengetone"
            tag.contains("rock") -> "Rock"
            tag.contains("pop") -> "Pop"
            else -> "Other"
        }
    }

    /** Turns a genre name from an online catalogue into one of ours. */
    fun map(raw: String?): String {
        val g = (raw ?: "").lowercase()
        if (g.isEmpty()) return ""
        return when {
            Regex("gospel|christian|worship|praise").containsMatchIn(g) -> "Gospel"
            g.contains("dancehall") -> "Dancehall"
            g.contains("reggae") -> "Reggae"
            g.contains("amapiano") -> "Amapiano"
            g.contains("genge") -> "Gengetone"
            g.contains("bongo") -> "Bongo"
            g.contains("afro") || g.contains("african") -> "Afrobeats"
            g.contains("drill") -> "Drill"
            g.contains("hip") || g.contains("rap") -> "Hip hop"
            Regex("r&b|rnb|soul").containsMatchIn(g) -> "R&B"
            g.contains("rock") || g.contains("alternative") -> "Rock"
            g.contains("pop") -> "Pop"
            else -> "Other"
        }
    }
}
