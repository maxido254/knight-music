package com.knight.get

import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Small helpers for the public music sites the automation asks. */
object Online {
    fun enc(s: String): String = URLEncoder.encode(s, "UTF-8")

    private fun open(url: String): HttpURLConnection {
        val con = URL(url).openConnection() as HttpURLConnection
        con.connectTimeout = 12000
        con.readTimeout = 15000
        con.setRequestProperty("User-Agent", "KnightAdmin/2.0 (knight-music admin app)")
        return con
    }

    fun json(url: String): JSONObject {
        val con = open(url)
        try {
            if (con.responseCode !in 200..299) throw IOException("${con.responseCode}")
            return JSONObject(con.inputStream.use { it.readBytes().decodeToString() })
        } finally { con.disconnect() }
    }

    /** A picture, or null when it cannot be downloaded or is too small to be real. */
    fun bytes(url: String, max: Int = 8_000_000): ByteArray? = try {
        val con = open(url)
        try {
            if (con.responseCode !in 200..299) null
            else con.inputStream.use { it.readBytes() }.takeIf { it.size in 501..max }
        } finally { con.disconnect() }
    } catch (e: IOException) { null }

    private var lastCall = 0L

    /** Name has no artist ("ckay love nwantiti remix"): Deezer's catalogue says who starts it. Returns artist and title, or null. */
    fun splitName(text: String): Pair<String, String>? {
        synchronized(this) {
            val wait = lastCall + 300 - System.currentTimeMillis()
            lastCall = System.currentTimeMillis() + maxOf(0L, wait)
            if (wait > 0) Thread.sleep(wait)
        }
        return try {
            val data = json("https://api.deezer.com/search?limit=15&q=${enc(text)}").optJSONArray("data") ?: return null
            val names = (0 until data.length()).map { data.optJSONObject(it)?.optJSONObject("artist")?.str("name").orEmpty() }
            Names.splitWithCatalogue(text, names)
        } catch (e: Exception) { null }
    }
}
