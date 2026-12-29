package com.knight.get

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

const val GRAB = "grab"       // from a website, on to Knight Music or the Downloads folder
const val OFFLINE = "offline" // from Knight Music on to this phone

data class Work(
    val id: String, val kind: String, val title: String, val url: String = "", val height: Int = 0,
    val song: String = "", val songId: String = "", val urgent: Boolean = false,
    val status: String = "Waiting", val percent: Int = 0, val tries: Int = 0,
    val retryAt: Long = 0, val running: Boolean = false, val failed: Boolean = false, val done: Boolean = false,
)

/**
 * Work still to do. Downloads from websites are saved to disk, so they survive the app being closed
 * or the phone restarting. Saving songs to the phone is not saved: it starts again from the library list.
 */
object Queue {
    private lateinit var file: File
    private lateinit var jobsDir: File

    var jobs by mutableStateOf(listOf<Work>())
        private set

    fun init(c: Context) {
        file = File(c.filesDir, "queue.json")
        jobsDir = File(c.filesDir, "jobs")
        jobs = runCatching {
            val a = JSONArray(file.readText())
            (0 until a.length()).map { i ->
                val j = a.getJSONObject(i)
                Work(j.getString("id"), GRAB, j.getString("title"), url = j.optString("url"), height = j.optInt("height"),
                    status = j.optString("status", "Waiting"), tries = j.optInt("tries"), failed = j.optBoolean("failed"))
            }
        }.getOrDefault(emptyList())
    }

    fun dir(w: Work) = File(jobsDir, w.id)

    @Synchronized
    private fun save() {
        val a = JSONArray()
        jobs.filter { it.kind == GRAB && !it.done }.forEach {
            a.put(JSONObject().put("id", it.id).put("title", it.title).put("url", it.url).put("height", it.height)
                .put("status", it.status).put("tries", it.tries).put("failed", it.failed))
        }
        val tmp = File(file.path + ".tmp")
        tmp.writeText(a.toString())
        tmp.renameTo(file)
    }

    @Synchronized
    fun grab(url: String, title: String, height: Int): Boolean {
        if (jobs.any { it.kind == GRAB && !it.done && it.url == url && it.height == height }) return false
        jobs = jobs + Work(UUID.randomUUID().toString(), GRAB, title, url = url, height = height)
        save()
        return true
    }

    @Synchronized
    fun offline(songs: List<JSONObject>, first: Boolean = false) {
        val want = songs.filter { !Offline.has(it) }
        if (want.isEmpty()) return
        val ids = want.map { it.str("id") }.toSet()
        // A song picked by hand goes to the front, even if it was already waiting further back.
        val rest = if (first) jobs.filter { !(it.kind == OFFLINE && it.songId in ids && !it.running) } else jobs
        val queued = rest.filter { it.kind == OFFLINE }.map { it.songId }.toHashSet()
        val add = want.filter { it.str("id") !in queued }.map {
            Work(UUID.randomUUID().toString(), OFFLINE, it.str("title"), song = it.toString(), songId = it.str("id"), urgent = first)
        }
        jobs = if (first) add + rest else rest + add
    }

    @Synchronized
    fun update(id: String, persist: Boolean = true, change: (Work) -> Work) {
        jobs = jobs.map { if (it.id == id) change(it) else it }
        if (persist) save()
    }

    fun exists(id: String) = jobs.any { it.id == id }

    fun running(kind: String) = jobs.count { it.kind == kind && it.running }

    fun anyRunning() = jobs.any { it.running }

    /** The next job to start. When [bulk] is false only songs picked by hand are started. */
    fun next(kind: String, bulk: Boolean = true): Work? {
        val now = System.currentTimeMillis()
        return jobs.firstOrNull {
            it.kind == kind && !it.done && !it.failed && !it.running && it.retryAt <= now && (bulk || it.urgent)
        }
    }

    fun pending() = jobs.any { !it.done && !it.failed }

    @Synchronized
    fun retry(id: String) = update(id) { it.copy(failed = false, tries = 0, retryAt = 0, status = "Waiting") }

    @Synchronized
    fun retryFailed() {
        jobs = jobs.map { if (it.failed) it.copy(failed = false, tries = 0, retryAt = 0, status = "Waiting") else it }
        save()
    }

    @Synchronized
    fun remove(id: String) {
        val w = jobs.firstOrNull { it.id == id } ?: return
        jobs = jobs - w
        if (w.kind == GRAB) { dir(w).deleteRecursively(); save() }
    }

    @Synchronized
    fun clearFinished() {
        jobs = jobs.filter { !it.done && !it.failed }
        save()
    }

    /** Stops every song still waiting to be saved to the phone. */
    @Synchronized
    fun stopOffline() { jobs = jobs.filter { !(it.kind == OFFLINE && !it.running) } }
}
