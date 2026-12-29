package com.knight.get

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.yausername.youtubedl_android.YoutubeDLRequest
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class Item(val url: String, val title: String, val by: String, val seconds: Int)

/** The Find screen: searching. The downloading itself is done by TransferService. */
class Downloader(app: Application) : AndroidViewModel(app) {
    var query by mutableStateOf("")
    var audio by mutableStateOf(true)
    var soundCloud by mutableStateOf(false)
    var playlist by mutableStateOf(false)
    var busy by mutableStateOf(false)
    var status by mutableStateOf("Search for a song, or paste a link")
    var results by mutableStateOf(listOf<Item>())
    val picked = mutableStateListOf<String>()

    private fun task(block: suspend CoroutineScope.() -> Unit) {
        busy = true
        viewModelScope.launch {
            try { withContext(Dispatchers.IO, block) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { status = e.message?.substringAfter("ERROR: ")?.take(300) ?: "Failed" }
            finally { busy = false }
        }
    }

    fun search() {
        val q = query.trim()
        if (busy || q.isEmpty()) return
        val link = Regex("https?://\\S+").find(q)?.value
        // One link to one video needs no search: it goes straight to Transfers, which saves a full yt-dlp run.
        if (link != null && link == q && !playlist) {
            queue(link, link, if (audio) 0 else 1080)
            query = ""
            return
        }
        status = "Searching…"
        task {
            Engine.ensure(getApplication())
            val target = link ?: "${if (soundCloud) "scsearch" else "ytsearch"}20:$q"
            val request = YoutubeDLRequest(target).apply {
                addOption("--flat-playlist")
                addOption("-J")
                addOption("--no-warnings")
                addOption("--force-ipv4")
                addOption("--socket-timeout", "20")
                addOption(if (playlist) "--yes-playlist" else "--no-playlist")
                addOption("--playlist-end", "100")
            }
            val json = JSONObject(YoutubeDL.getInstance().execute(request).out)
            val entries = json.optJSONArray("entries")
            val list = if (entries == null) listOf(json)
                else (0 until entries.length()).mapNotNull { entries.optJSONObject(it) }
            results = list.mapNotNull { e ->
                val url = e.str("webpage_url").ifEmpty { e.str("url") }
                if (url.isEmpty()) null else Item(
                    url, e.str("title").ifEmpty { url.substringAfterLast('/').replace('-', ' ') },
                    e.str("channel").ifEmpty { e.str("uploader") }, e.optDouble("duration", 0.0).toInt())
            }.distinctBy { it.url }
            picked.clear()
            status = if (results.isEmpty()) "Nothing found" else "${results.size} found. Tap to select."
        }
    }

    /** Adds a song to Transfers. height 0 means audio only. */
    fun queue(url: String, title: String, height: Int) {
        val added = Queue.grab(url, title, height)
        status = if (added) "Added to Transfers: $title" else "Already in Transfers"
        TransferService.start(getApplication())
    }

    fun download() {
        val n = picked.size
        results.filter { it.url in picked }.forEach { queue(it.url, it.title, if (audio) 0 else 1080) }
        status = "Added $n to Transfers"
        picked.clear()
    }

    fun update() {
        if (busy) return
        status = "Updating yt-dlp…"
        task {
            Engine.update(getApplication(), force = true)
            status = "yt-dlp is up to date"
        }
    }
}
