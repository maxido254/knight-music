package com.knight.get

import android.app.Application
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

/** The Songs screen: the library list, shown at once from the saved copy and refreshed in the background. */
class SongsVm(app: Application) : AndroidViewModel(app) {
    class Row(val song: JSONObject) {
        val id = song.str("id")
        val title = song.str("title")
        val credit = song.str("credit").ifEmpty { song.str("artist") }
        val hay = "$title $credit ${song.str("album")}".lowercase()
    }

    var rows by mutableStateOf(listOf<Row>())
        private set
    var dupes by mutableStateOf(listOf<List<JSONObject>>())
        private set
    var connected by mutableStateOf(Library.cfg != null)
        private set
    var busy by mutableStateOf(false)
        private set
    var status by mutableStateOf("")
        private set
    var editing by mutableStateOf<JSONObject?>(null)
    var showDupes by mutableStateOf(false)

    private var seenChanges = Auto.changes

    init {
        if (connected) viewModelScope.launch(Dispatchers.IO) {
            show(Library.cachedSongs())
            refreshNow()
        }
    }

    private fun show(list: List<JSONObject>) {
        Player.library = list
        rows = list.map(::Row)
        dupes = Dupes.groups(list)
    }

    private fun afterLoad(list: List<JSONObject>) {
        Offline.prune(list.map { it.str("id") }.toSet())
        if (Prefs.keepAll) {
            Queue.offline(list)
            TransferService.start(getApplication())
        }
        Auto.sortSoon(getApplication())
    }

    private fun refreshNow() {
        if (busy) return
        busy = true
        status = "Updating…"
        try {
            val list = Library.refresh()
            show(list)
            afterLoad(list)
            status = ""
        } catch (e: Exception) {
            status = when (e) {
                is java.net.UnknownHostException, is java.net.SocketTimeoutException, is java.net.ConnectException ->
                    "No internet. Showing the saved list."
                else -> e.message ?: "Could not update"
            }
        }
        busy = false
    }

    fun refresh() {
        if (!connected || busy) return
        viewModelScope.launch(Dispatchers.IO) { refreshNow() }
    }

    /** Shows what the background jobs saved, without asking the bucket again. */
    fun reloadIfChanged(n: Int) {
        if (n == seenChanges) return
        seenChanges = n
        viewModelScope.launch(Dispatchers.IO) { show(Library.cachedSongs()) }
    }

    private fun work(label: String, block: () -> Unit) {
        if (busy) return
        busy = true
        status = label
        viewModelScope.launch(Dispatchers.IO) {
            try {
                block()
                status = ""
            } catch (e: Exception) {
                status = e.message ?: "Failed"
            }
            busy = false
        }
    }

    fun connect(cfg: Cfg, done: (String?) -> Unit) {
        if (busy) return
        busy = true
        status = "Connecting…"
        viewModelScope.launch(Dispatchers.IO) {
            val error = try { Library.connect(getApplication(), cfg); null }
                catch (e: Exception) { e.message ?: "Could not connect" }
            if (error == null) {
                connected = true
                val list = Library.cachedSongs()
                show(list)
                afterLoad(list)
            }
            status = error ?: ""
            busy = false
            withContext(Dispatchers.Main) { done(error) }
        }
    }

    fun disconnect() {
        Library.disconnect(getApplication())
        connected = false
        rows = emptyList()
        dupes = emptyList()
        Player.library = emptyList()
        Player.stop()
        status = ""
    }

    fun play(r: Row) {
        if (Offline.has(r.song)) {
            Player.play(Player.library, r.song)
            return
        }
        if (Library.cfg == null) return
        Queue.offline(listOf(r.song), first = true)
        Player.playWhenReady(r.song)
        TransferService.start(getApplication())
        Toast.makeText(getApplication(), "Saving it on this phone, then it plays", Toast.LENGTH_SHORT).show()
    }

    fun keepOnPhone(r: Row) {
        Queue.offline(listOf(r.song), first = true)
        TransferService.start(getApplication())
    }

    fun removeFromPhone(r: Row) = Offline.remove(r.song)

    fun saveAllOffline() {
        Queue.offline(rows.map { it.song })
        TransferService.start(getApplication())
        Toast.makeText(getApplication(), "Saving songs on this phone. See Transfers.", Toast.LENGTH_SHORT).show()
    }

    fun save(song: JSONObject, title: String, artists: String, genre: String) {
        val id = song.str("id")
        val before = if (song.str("catBy") == "admin") song.str("category") else ""
        editing = null
        work("Saving…") {
            Library.edit(id, title, artists, if (genre == before) null else genre)
            show(Library.cachedSongs())
        }
    }

    fun deleteSongs(songs: List<JSONObject>) {
        editing = null
        work("Deleting…") {
            Library.deleteMany(songs)
            songs.forEach { Offline.remove(it) }
            show(Library.cachedSongs())
        }
    }

    fun publishNow() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                if (Library.flush() > 0) { Auto.changed(); Auto.sortSoon(getApplication()) }
            } catch (e: IOException) {
                status = e.message ?: "Could not add the songs"
            }
        }
    }
}
