package com.knight.get

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Environment
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Works through the queue, even with the app in the background or the screen off.
 * Songs from websites go on to Knight Music, and songs from Knight Music are saved on the phone.
 */
class TransferService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var loop: kotlinx.coroutines.Job? = null
    private var wake: PowerManager.WakeLock? = null
    private var wifi: WifiManager.WifiLock? = null
    private val flushing = AtomicBoolean(false)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            startForeground(1, note("Getting ready"), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (loop?.isActive != true) loop = scope.launch { work() }
        return START_STICKY
    }

    private suspend fun work() {
        wake = (getSystemService(Context.POWER_SERVICE) as PowerManager)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "knight:transfers")
            .apply { setReferenceCounted(false); acquire(3 * 3600_000L) }
        wifi = (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager)
            .createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "knight:transfers").apply { setReferenceCounted(false); acquire() }
        var stagedSince = 0L
        var lastFlush = 0L
        try {
            while (Queue.pending() || Library.staged() > 0) {
                val now = System.currentTimeMillis()
                val online = online()
                val staged = Library.staged()
                if (online) {
                    // One lane for websites and three for saving songs on the phone, so a long video does not hold up music.
                    for ((kind, limit) in listOf(GRAB to 1, OFFLINE to 3)) {
                        while (Queue.running(kind) < limit) {
                            val bulk = !(kind == OFFLINE && Prefs.wifiOnly && metered())
                            val w = Queue.next(kind, bulk) ?: break
                            Queue.update(w.id, persist = false) { it.copy(running = true, percent = 0, status = "Starting") }
                            scope.launch(Dispatchers.IO) { handle(w) }
                        }
                    }
                    // New songs are added to the library a few at a time: one save for many songs.
                    if (staged > 0 && stagedSince == 0L) stagedSince = now
                    if (staged == 0) stagedSince = 0L
                    val waiting = Queue.jobs.any { it.kind == GRAB && !it.done && !it.failed }
                    val due = staged >= 5 || !waiting || (stagedSince > 0 && now - stagedSince > 60_000)
                    if (staged > 0 && due && now - lastFlush > 15_000 && flushing.compareAndSet(false, true)) {
                        lastFlush = now
                        scope.launch(Dispatchers.IO) {
                            try {
                                if (Library.flush() > 0) { Auto.changed(); Auto.sortSoon(this@TransferService) }
                            } catch (e: Exception) {
                                // Kept in the outbox: tried again in 15 seconds.
                            } finally { flushing.set(false) }
                        }
                    }
                }
                val active = Queue.jobs.firstOrNull { it.running }
                val left = Queue.jobs.count { !it.done && !it.failed }
                val text = when {
                    !online -> "Waiting for internet ($left left)"
                    active != null -> "${active.status} ${active.percent}%  ${active.title}  ($left left)"
                    staged > 0 -> "Adding $staged song${if (staged == 1) "" else "s"} to the library"
                    else -> "$left waiting"
                }
                getSystemService(NotificationManager::class.java).notify(1, note(text))
                delay(1000)
            }
        } finally {
            wake?.let { if (it.isHeld) it.release() }
            wifi?.let { if (it.isHeld) it.release() }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun handle(w: Work) {
        try {
            if (w.kind == OFFLINE) {
                keep(w)
                Queue.remove(w.id)
            } else {
                val message = grab(w)
                Queue.update(w.id) { it.copy(running = false, done = true, percent = 100, status = message) }
                Queue.dir(w).deleteRecursively()
            }
        } catch (e: Exception) {
            if (!Queue.exists(w.id)) return // the person removed it
            val why = e.message?.substringAfter("ERROR: ")?.take(200) ?: "Failed"
            // Losing the signal is not the job's fault, so it does not count as a try.
            val tries = if (online()) w.tries + 1 else w.tries
            val giveUp = tries >= 5 || e is Fatal
            if (w.kind == GRAB && tries == 2 && online()) runCatching { Engine.update(this, force = true) }
            Queue.update(w.id) {
                it.copy(running = false, tries = tries, failed = giveUp, percent = 0,
                    retryAt = System.currentTimeMillis() + 10_000L * tries * tries,
                    status = if (giveUp) why else "Will try again: $why")
            }
        }
    }

    private fun keep(w: Work) {
        val song = JSONObject(w.song)
        if (Offline.has(song)) return
        runCatching { Offline.fetchCover(song) }
        Library.download(song.str("file"), Offline.audio(song), song.optLong("size"), { Queue.exists(w.id) }) { p ->
            Queue.update(w.id, persist = false) { it.copy(percent = p, status = "Saving on phone") }
        }
        Offline.changed()
        Player.ready(song)
    }

    private class Plan(val client: String?, val anyAudio: Boolean)

    // android_vr needs no JavaScript to unlock the fast download links, and the phone has no JavaScript engine for yt-dlp.
    // If it fails, yt-dlp's own choice of client is tried next.
    private fun plans(w: Work): List<Plan> {
        val youtube = w.url.contains("youtu", ignoreCase = true)
        return if (w.height == 0) {
            if (youtube) listOf(Plan("android_vr", false), Plan(null, false), Plan(null, true))
            else listOf(Plan(null, false), Plan(null, true))
        } else {
            if (youtube) listOf(Plan("android_vr", false), Plan(null, false)) else listOf(Plan(null, false))
        }
    }

    private fun request(w: Work, dir: File, plan: Plan) = YoutubeDLRequest(w.url).apply {
        addOption("-o", "${dir.absolutePath}/%(title).150B.%(ext)s")
        addOption("--no-playlist")
        addOption("--no-mtime")
        addOption("--continue")
        addOption("--no-warnings")
        addOption("--force-ipv4")
        addOption("--retries", "10")
        addOption("--fragment-retries", "10")
        addOption("--socket-timeout", "20")
        addOption("--concurrent-fragments", "4")
        if (plan.client != null) addOption("--extractor-args", "youtube:player_client=${plan.client}")
        if (w.height == 0) {
            // The title, artist and cover are read from yt-dlp's notes and picture files, so nothing is
            // written into the audio file: that saves two slow passes of ffmpeg on a small phone.
            addOption("--write-thumbnail")
            addOption("--write-info-json")
            if (plan.anyAudio) {
                addOption("-f", "bestaudio/best")
                addOption("-x")
                addOption("--audio-format", "m4a")
            } else addOption("-f", "bestaudio[ext=m4a]")
        } else {
            addOption("-S", "res:${w.height},vcodec:h264,acodec:m4a")
            addOption("--merge-output-format", "mp4")
        }
    }

    private val AUDIO = listOf("m4a", "mp3", "opus", "ogg", "aac", "flac", "wav", "webm")
    private val VIDEO = listOf("mp4", "mkv", "webm", "mov")
    private val IMAGE = listOf("jpg", "jpeg", "png", "webp")

    private fun grab(w: Work): String {
        Engine.ensure(this)
        val dir = Queue.dir(w).apply { mkdirs() }
        val marker = File(dir, "downloaded")
        // Kept on disk: a failed upload is tried again without downloading the song again.
        if (!marker.exists()) {
            var last: Exception? = null
            var tick = 0L
            for (plan in plans(w)) {
                try {
                    YoutubeDL.getInstance().execute(request(w, dir, plan), w.id) { percent, _, _ ->
                        val t = SystemClock.elapsedRealtime()
                        if (percent >= 0 && t - tick > 500) {
                            tick = t
                            Queue.update(w.id, persist = false) { it.copy(percent = percent.toInt(), status = "Downloading") }
                        }
                    }
                    last = null
                    break
                } catch (e: YoutubeDL.CanceledException) {
                    throw e
                } catch (e: Exception) {
                    last = e
                    if (!Queue.exists(w.id)) throw e
                }
            }
            if (last != null) throw last
            marker.createNewFile()
        }
        if (!Queue.exists(w.id)) error("Removed")
        val files = dir.listFiles().orEmpty()
        val info = files.firstOrNull { it.name.endsWith(".info.json") }
        val thumb = files.filter { it.extension.lowercase() in IMAGE }.maxByOrNull { it.length() }
        val wanted = if (w.height == 0) AUDIO else VIDEO
        val file = files.filter { it.extension.lowercase() in wanted && !it.name.endsWith(".part") }.maxByOrNull { it.length() }
        if (file == null) { marker.delete(); error("No file was produced") }

        if (w.height == 0 && Library.cfg != null) {
            Queue.update(w.id) { it.copy(status = "Uploading", percent = 0) }
            val data = JSONObject(info?.readText() ?: "{}")
            data.str("title").takeIf { it.isNotEmpty() }?.let { t -> Queue.update(w.id, persist = false) { it.copy(title = t) } }
            val result = Library.prepare(file, thumb, data)
            if (!result.added) return "Already in the library"
            runCatching { Offline.adopt(result.song, file) }
            return "Uploaded. Adding to the library…"
        }
        save(file)
        return "Saved to Download/KnightGet"
    }

    private fun save(file: File) {
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, file.name)
            put(MediaStore.Downloads.MIME_TYPE,
                MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension) ?: "application/octet-stream")
            put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/KnightGet")
        }
        val uri = contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("Could not save the file")
        try {
            contentResolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun online(): Boolean {
        val cm = getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    private fun metered() = getSystemService(ConnectivityManager::class.java).isActiveNetworkMetered

    private fun note(text: String): Notification {
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel("transfers", "Downloads", NotificationManager.IMPORTANCE_LOW))
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, "transfers").setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("Knight Admin").setContentText(text).setContentIntent(open)
            .setOngoing(true).setOnlyAlertOnce(true).build()
    }

    // Android 15 limits how long this kind of service may run. The queue is on disk and carries on later.
    override fun onTimeout(startId: Int, fgsType: Int) { stopSelf() }

    override fun onDestroy() {
        scope.cancel()
        Queue.jobs.filter { it.running }.forEach { j ->
            runCatching { YoutubeDL.getInstance().destroyProcessById(j.id) }
            Queue.update(j.id, persist = false) { it.copy(running = false, status = "Waiting") }
        }
        wake?.let { if (it.isHeld) it.release() }
        wifi?.let { if (it.isHeld) it.release() }
        super.onDestroy()
    }

    companion object {
        fun start(c: Context) {
            if (Queue.pending() || Library.staged() > 0)
                runCatching { c.startForegroundService(Intent(c, TransferService::class.java)) }
        }

        fun cancel(id: String) {
            Queue.remove(id)
            runCatching { YoutubeDL.getInstance().destroyProcessById(id) }
        }
    }
}
