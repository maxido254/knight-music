package com.knight.get

import android.content.Context
import kotlinx.coroutines.delay
import java.io.File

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
    private fun find(c: Context, name: String): ByteArray? {
        for (source in listOf(::fromDeezer, ::fromWikipedia)) {
            val hit = try { source(name) } catch (e: Exception) { null } ?: continue
            val raw = Online.bytes(hit.url) ?: continue
            val tmp = File(c.cacheDir, "artist-${System.nanoTime()}")
            try {
                tmp.writeBytes(raw)
                Library.square(tmp)?.let { return it }
            } finally { tmp.delete() }
        }
        return null
    }

    private fun readTried(c: Context): MutableMap<String, Long> {
        val sp = c.getSharedPreferences("pictures", 0)
        return sp.all.mapNotNull { (k, v) -> (v as? Long)?.let { k to it } }.toMap().toMutableMap()
    }

    fun forget(c: Context) { c.getSharedPreferences("pictures", 0).edit().clear().apply() }

    suspend fun run(c: Context, show: (String) -> Unit) {
        val sp = c.getSharedPreferences("pictures", 0)
        val tried = readTried(c)
        val have = Library.imageKeys()
        val now = System.currentTimeMillis()
        val todo = LinkedHashMap<String, String>()
        for (s in Library.cachedSongs()) for (n in Names.artistsOf(s)) {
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
            saved += Library.addArtistPictures(batch)
            batch.keys.forEach { found.remove(it) }
        }
        for ((k, name) in todo) {
            // Same rule as the genre sorter: stay out of the way of downloads and uploads.
            while (Queue.jobs.any { it.kind == GRAB && it.running } || Library.staged() > 0) delay(5000)
            i++
            show("Finding artist pictures: $i of ${todo.size} · $name")
            val pic = find(c, name)
            if (pic != null) found[k] = pic
            else sp.edit().putLong(k, now).apply()
            if (found.size >= 8) flush()
            delay(400)
        }
        flush()
        show("Artist pictures added: $saved")
        delay(10000)
        show("")
    }
}
