package knight

import android.content.ContentValues
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.RingtoneManager
import android.net.Uri
import android.provider.MediaStore
import android.provider.Settings
import java.io.File
import java.nio.ByteBuffer

/** Cuts a piece out of a song and makes it a phone sound. No audio is re-encoded, so cutting is instant. */
object Ringtones {
    /** Returns null when it worked, or a short reason when it did not. */
    fun cut(src: File, startSec: Double, endSec: Double, out: File): String? {
        val ex = MediaExtractor()
        try {
            ex.setDataSource(src.path)
            val track = (0 until ex.trackCount).firstOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true }
                ?: return "This file has no sound to cut"
            val format = ex.getTrackFormat(track)
            val mime = format.getString(MediaFormat.KEY_MIME) ?: ""
            ex.selectTrack(track)
            val startUs = (startSec * 1_000_000).toLong()
            val endUs = (endSec * 1_000_000).toLong()
            ex.seekTo(startUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            val buf = ByteBuffer.allocate(1 shl 20)
            val info = MediaCodec.BufferInfo()
            out.parentFile?.mkdirs()
            out.delete()
            when (mime) {
                "audio/mp4a-latm", "audio/opus" -> {
                    val muxer = MediaMuxer(out.path, if (mime == "audio/opus") MediaMuxer.OutputFormat.MUXER_OUTPUT_OGG else MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
                    val t = muxer.addTrack(format)
                    muxer.start()
                    var first = -1L
                    while (true) {
                        info.size = ex.readSampleData(buf, 0)
                        if (info.size < 0) break
                        val time = ex.sampleTime
                        if (time > endUs) break
                        if (time >= startUs) {
                            if (first < 0) first = time
                            info.offset = 0
                            info.presentationTimeUs = time - first
                            info.flags = ex.sampleFlags
                            muxer.writeSampleData(t, buf, info)
                        }
                        ex.advance()
                    }
                    muxer.stop(); muxer.release()
                    if (first < 0) return "Nothing to cut at that spot"
                }
                "audio/mpeg" -> out.outputStream().use { o ->
                    val bytes = ByteArray(1 shl 20)
                    var wrote = false
                    while (true) {
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) break
                        val time = ex.sampleTime
                        if (time > endUs) break
                        if (time >= startUs) { buf.position(0); buf.get(bytes, 0, n); o.write(bytes, 0, n); wrote = true }
                        ex.advance()
                    }
                    if (!wrote) return "Nothing to cut at that spot"
                }
                else -> return "This song's format can't be cut. Try a song saved as m4a or mp3."
            }
            return null
        } catch (e: Exception) {
            return "Could not cut this song"
        } finally {
            runCatching { ex.release() }
        }
    }

    fun extension(src: File): String {
        val ex = MediaExtractor()
        return try {
            ex.setDataSource(src.path)
            when ((0 until ex.trackCount).firstNotNullOfOrNull { ex.getTrackFormat(it).getString(MediaFormat.KEY_MIME)?.takeIf { m -> m.startsWith("audio/") } }) {
                "audio/mpeg" -> "mp3"
                "audio/opus" -> "ogg"
                else -> "m4a"
            }
        } catch (e: Exception) { "m4a" } finally { runCatching { ex.release() } }
    }

    /** kind: 1 ringtone, 2 notification, 4 alarm. Returns what happened, to show to the person. */
    fun save(file: File, title: String, kind: Int): String {
        val app = Platform.app
        val folder = when (kind) { 2 -> "Notifications"; 4 -> "Alarms"; else -> "Ringtones" }
        val dir = when (kind) { 2 -> android.os.Environment.DIRECTORY_NOTIFICATIONS; 4 -> android.os.Environment.DIRECTORY_ALARMS; else -> android.os.Environment.DIRECTORY_RINGTONES }
        val mime = when (file.extension) { "mp3" -> "audio/mpeg"; "ogg" -> "audio/ogg"; else -> "audio/mp4" }
        val name = title.replace(Regex("[^\\p{L}\\p{N} ._-]"), "").trim().ifEmpty { "Knight sound" } + "." + file.extension
        val resolver = app.contentResolver
        val base = MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val path = "$dir/Knight/"
        // Pressing Set a second time (after allowing settings) reuses the saved copy instead of making another.
        var uri: Uri? = runCatching {
            resolver.query(base, arrayOf(MediaStore.Audio.Media._ID), "${MediaStore.Audio.Media.DISPLAY_NAME}=? AND ${MediaStore.Audio.Media.RELATIVE_PATH}=?", arrayOf(name, path), null)?.use {
                if (it.moveToFirst()) Uri.withAppendedPath(base, it.getLong(0).toString()) else null
            }
        }.getOrNull()
        if (uri == null) {
            val v = ContentValues().apply {
                put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                put(MediaStore.Audio.Media.TITLE, name.substringBeforeLast('.'))
                put(MediaStore.Audio.Media.MIME_TYPE, mime)
                put(MediaStore.Audio.Media.RELATIVE_PATH, path)
                put(MediaStore.Audio.Media.IS_RINGTONE, kind == 1)
                put(MediaStore.Audio.Media.IS_NOTIFICATION, kind == 2)
                put(MediaStore.Audio.Media.IS_ALARM, kind == 4)
                put(MediaStore.Audio.Media.IS_MUSIC, false)
            }
            uri = runCatching { resolver.insert(base, v) }.getOrNull() ?: return "Could not save the sound"
            val wrote = runCatching { resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } } }.isSuccess
            if (!wrote) { runCatching { resolver.delete(uri, null, null) }; return "Could not save the sound" }
        }
        val label = when (kind) { 2 -> "notification sound"; 4 -> "alarm sound"; else -> "ringtone" }
        if (!Settings.System.canWrite(app)) {
            runCatching {
                app.startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:" + app.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return "Saved. Allow \"Modify system settings\" for this app, come back and press Set again. You can also pick it in your phone's sound settings."
        }
        return runCatching {
            RingtoneManager.setActualDefaultRingtoneUri(app, kind, uri)
            "Your $label is set"
        }.getOrDefault("Saved. Pick it in your phone's sound settings.")
    }
}
