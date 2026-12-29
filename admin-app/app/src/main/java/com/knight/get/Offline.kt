package com.knight.get

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File

/** The songs and covers kept on this phone. */
object Offline {
    private lateinit var root: File

    /** Goes up whenever a file is added or removed, so screens redraw. */
    var version by mutableIntStateOf(0)
        private set

    fun init(c: Context) { root = File(c.filesDir, "offline") }

    private fun safe(s: String) = s.replace(Regex("[^A-Za-z0-9_-]"), "_")

    fun audio(song: JSONObject) =
        File(root, "music/${safe(song.str("id"))}.${safe(song.str("format").ifEmpty { "m4a" })}")

    fun coverFile(path: String) = File(root, "covers/" + path.substringAfterLast('/'))

    fun cover(song: JSONObject): File? = song.str("cover").takeIf { it.isNotEmpty() }?.let { coverFile(it) }

    fun has(song: JSONObject) = audio(song).exists()

    @Synchronized
    fun changed() { version++ }

    fun putCover(path: String, bytes: ByteArray) {
        val f = coverFile(path)
        if (f.exists()) return
        f.parentFile?.mkdirs()
        f.writeBytes(bytes)
    }

    fun fetchCover(song: JSONObject) {
        val c = cover(song) ?: return
        if (!c.exists()) Library.download(song.str("cover"), c, 0, { true }) {}
    }

    /** Keeps a copy of a song that was just uploaded, so it does not have to be downloaded again. */
    fun adopt(song: JSONObject, file: File) {
        val to = audio(song)
        to.parentFile?.mkdirs()
        file.copyTo(to, overwrite = true)
        changed()
    }

    fun remove(song: JSONObject) {
        audio(song).delete()
        File(audio(song).path + ".part").delete()
        changed()
    }

    fun removeAll() {
        File(root, "music").deleteRecursively()
        changed()
    }

    fun bytes(): Long = File(root, "music").listFiles().orEmpty().sumOf { it.length() }

    fun count(): Int = File(root, "music").listFiles().orEmpty().count { !it.name.endsWith(".part") }

    /** Deletes saved songs that are no longer in the library. */
    fun prune(ids: Set<String>) {
        if (ids.isEmpty()) return
        val keep = ids.map { safe(it) }.toSet()
        var removed = false
        File(root, "music").listFiles()?.forEach { f ->
            if (f.name.substringBefore('.') !in keep) { f.delete(); removed = true }
        }
        if (removed) changed()
    }
}
