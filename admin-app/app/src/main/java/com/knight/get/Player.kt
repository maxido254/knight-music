package com.knight.get

import android.content.ComponentName
import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player as Media
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import org.json.JSONObject

/** What the screens use to control the player service. */
object Player {
    private var controller: MediaController? = null
    private var connecting = false
    private var wanted = ""

    /** The songs of the library in order. Only the ones saved on the phone can be played. */
    @Volatile var library: List<JSONObject> = emptyList()

    var title by mutableStateOf("")
        private set
    var artist by mutableStateOf("")
        private set
    var playing by mutableStateOf(false)
        private set

    fun connect(context: Context) {
        if (controller != null || connecting) return
        connecting = true
        val app = context.applicationContext
        val future = MediaController.Builder(app, SessionToken(app, ComponentName(app, PlayerService::class.java))).buildAsync()
        future.addListener({
            connecting = false
            controller = runCatching { future.get() }.getOrNull()?.also { c ->
                c.addListener(object : Media.Listener {
                    override fun onEvents(player: Media, events: Media.Events) = read(player)
                })
                read(c)
            }
        }, ContextCompat.getMainExecutor(app))
    }

    private fun read(p: Media) {
        title = p.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty()
        artist = p.currentMediaItem?.mediaMetadata?.artist?.toString().orEmpty()
        playing = p.isPlaying
    }

    private fun item(s: JSONObject): MediaItem {
        val uri = Uri.fromFile(Offline.audio(s))
        val art = Offline.cover(s)?.takeIf { it.exists() }?.let { Uri.fromFile(it) }
        return MediaItem.Builder().setMediaId(s.str("id"))
            .setRequestMetadata(MediaItem.RequestMetadata.Builder().setMediaUri(uri).build())
            .setMediaMetadata(MediaMetadata.Builder().setTitle(s.str("title"))
                .setArtist(s.str("credit").ifEmpty { s.str("artist") }).setArtworkUri(art).build())
            .build()
    }

    /** Plays the chosen song, then the saved songs that follow it. */
    fun play(songs: List<JSONObject>, song: JSONObject) {
        val c = controller ?: return
        wanted = ""
        val saved = songs.filter { Offline.has(it) }
        val at = saved.indexOfFirst { it.str("id") == song.str("id") }
        if (at < 0) return
        // A short stretch around the song: a very long queue does not fit through the player's connection.
        val from = maxOf(0, at - 20)
        val window = saved.drop(from).take(150)
        c.setMediaItems(window.map { item(it) }, at - from, 0L)
        c.prepare()
        c.play()
    }

    /** Play this song as soon as it has been saved on the phone. */
    fun playWhenReady(song: JSONObject) { wanted = song.str("id") }

    fun ready(song: JSONObject) {
        Handler(Looper.getMainLooper()).post { if (wanted == song.str("id")) play(library, song) }
    }

    fun toggle() { controller?.let { if (it.isPlaying) it.pause() else { it.prepare(); it.play() } } }
    fun next() { controller?.seekToNextMediaItem() }
    fun previous() { controller?.seekToPrevious() }
    fun seek(fraction: Float) { controller?.let { if (it.duration > 0) it.seekTo((fraction * it.duration).toLong()) } }
    fun position(): Pair<Long, Long> = controller?.let { it.currentPosition to it.duration.coerceAtLeast(0) } ?: (0L to 0L)
    fun stop() { controller?.let { it.stop(); it.clearMediaItems() } }
}
