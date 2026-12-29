package knight

import java.io.File

/** The Windows app still uses the laptop server. */
object Ytdl {
    const val available = false
    fun search(query: String, site: String): List<Found> = error("Not available")
    fun fetch(url: String): Fetched = error("Not available")
}
