package knight

import android.Manifest
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioAttributes
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.ConnectivityManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

object Platform {
    lateinit var app: Context
    var picker: (Boolean, Boolean, (List<File>) -> Unit) -> Unit = { _, _, _ -> }

    val dataDir: File get() = app.filesDir

    // A file in Documents stays after uninstalling. ANDROID_ID is the same again for an app signed with the same key,
    // and differs for every other app, so only this app on this phone can open it.
    private val vault get() = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS), ".knight/sign-in.bin")
    private val inner get() = File(app.filesDir, "sign-in.bin")

    private fun key(): SecretKeySpec {
        val id = Settings.Secure.getString(app.contentResolver, Settings.Secure.ANDROID_ID)
        return SecretKeySpec(MessageDigest.getInstance("SHA-256").digest("knight-vault:$id".toByteArray()), "AES")
    }

    fun saveVault(text: String?) {
        if (text == null) { inner.delete(); runCatching { vault.delete() }; return }
        val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        val bytes = c.iv + c.doFinal(text.toByteArray())
        inner.writeBytes(bytes)
        runCatching { vault.parentFile!!.mkdirs(); vault.writeBytes(bytes) }
    }

    /** True when the saved sign-in also exists outside the app, where a reinstall can find it. */
    fun vaultSaved(): Boolean = runCatching { vault.isFile }.getOrDefault(false)

    fun loadVault(): String? = sequenceOf(inner, vault).firstNotNullOfOrNull { f ->
        runCatching {
            val b = f.readBytes()
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
            String(c.doFinal(b, 12, b.size - 12))
        }.getOrNull()
    }

    /** A reinstall can find the saved sign-in, after asking for file access. */
    const val restoresSignIn = true

    /** Cutting a song into a phone ringtone is possible here. */
    const val ringtones = true
    fun cutAudio(src: File, start: Double, end: Double, out: File): String? = Ringtones.cut(src, start, end, out)
    fun cutExtension(src: File): String = Ringtones.extension(src)
    fun saveRingtone(file: File, title: String, kind: Int): String = Ringtones.save(file, title, kind)

    /** Asks once for the access the saved sign-in needs, then reports it. */
    @Composable
    fun VaultAccess(onGranted: () -> Unit) {
        val old = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (it.values.all { ok -> ok }) onGranted() }
        val new = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) onGranted()
        }
        LaunchedEffect(Unit) {
            if (Build.VERSION.SDK_INT >= 30) {
                if (Environment.isExternalStorageManager()) onGranted()
                else runCatching { new.launch(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:${app.packageName}"))) }
            } else old.launch(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE))
        }
    }

    /** Saving the whole library only happens on Wi-Fi, so it never eats mobile data. */
    fun unmetered(): Boolean {
        val c = app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return c.activeNetwork != null && !c.isActiveNetworkMetered
    }

    /** Decodes a picture. A [max] side keeps small list covers small, which matters on a phone with little memory. */
    fun decode(bytes: ByteArray, max: Int = 0): ImageBitmap {
        val o = BitmapFactory.Options()
        if (max > 0) {
            o.inJustDecodeBounds = true
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o)
            var n = 1
            while (minOf(o.outWidth, o.outHeight) / (n * 2) >= max) n *= 2
            o.inJustDecodeBounds = false
            o.inSampleSize = n
        }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, o).asImageBitmap()
    }

    fun shrink(bytes: ByteArray): ByteArray? {
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val side = minOf(src.width, src.height)
        val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val out = Bitmap.createScaledBitmap(square, minOf(600, side), minOf(600, side), true)
        return ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 86, it) }.toByteArray()
    }

    /** A plain cover with the artist's initials, for songs that come without a picture. */
    fun generatedCover(artist: String): ByteArray {
        val size = 600
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(bmp)
        val hue = ((Names.key(artist).hashCode() and 0x7fffffff) % 360).toFloat()
        val fill = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.LinearGradient(0f, 0f, size.toFloat(), size.toFloat(),
                android.graphics.Color.HSVToColor(floatArrayOf(hue, 0.55f, 0.45f)),
                android.graphics.Color.HSVToColor(floatArrayOf((hue + 40f) % 360f, 0.7f, 0.18f)),
                android.graphics.Shader.TileMode.CLAMP)
        }
        canvas.drawRect(0f, 0f, size.toFloat(), size.toFloat(), fill)
        val text = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textAlign = android.graphics.Paint.Align.CENTER
            textSize = 220f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val initials = artist.split(" ").filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "K" }
        canvas.drawText(initials, size / 2f, size / 2f + 75f, text)
        return ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.JPEG, 85, it) }.toByteArray()
    }

    /** Keeps downloads and uploads going when the app is not on screen. */
    fun keepAlive(on: Boolean) {
        runCatching {
            val i = Intent(app, WorkService::class.java)
            if (on) app.startForegroundService(i) else app.stopService(i)
        }
    }

    /** Copies a song into the phone's Music folder (Music/Knight), where other apps and file managers can see it. */
    fun exportSong(file: File, name: String): String {
        val ext = file.extension.ifEmpty { "m4a" }
        val mime = when (ext.lowercase()) { "mp3" -> "audio/mpeg"; "ogg", "opus" -> "audio/ogg"; "flac" -> "audio/flac"; "wav" -> "audio/x-wav"; else -> "audio/mp4" }
        val display = name.replace(Regex("[^\\p{L}\\p{N} ._,&()'-]"), "").trim().ifEmpty { "Song" } + "." + ext
        val resolver = app.contentResolver
        val base = android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI
        val path = Environment.DIRECTORY_MUSIC + "/Knight/"
        val exists = runCatching {
            resolver.query(base, arrayOf(android.provider.MediaStore.Audio.Media._ID),
                "${android.provider.MediaStore.Audio.Media.DISPLAY_NAME}=? AND ${android.provider.MediaStore.Audio.Media.RELATIVE_PATH}=?", arrayOf(display, path), null)?.use { it.moveToFirst() }
        }.getOrNull() == true
        if (exists) return "Already saved in Music/Knight"
        val v = android.content.ContentValues().apply {
            put(android.provider.MediaStore.Audio.Media.DISPLAY_NAME, display)
            put(android.provider.MediaStore.Audio.Media.MIME_TYPE, mime)
            put(android.provider.MediaStore.Audio.Media.RELATIVE_PATH, path)
            put(android.provider.MediaStore.Audio.Media.IS_MUSIC, true)
        }
        val uri = runCatching { resolver.insert(base, v) }.getOrNull() ?: return "Could not save the song"
        val ok = runCatching { resolver.openOutputStream(uri)!!.use { o -> file.inputStream().use { it.copyTo(o) } } }.isSuccess
        if (!ok) { runCatching { resolver.delete(uri, null, null) }; return "Could not save the song" }
        return "Saved in Music/Knight"
    }

    /** Keeps the music alive in the background while on. */
    fun playService(on: Boolean) {
        runCatching {
            val i = Intent(app, PlayService::class.java)
            if (on) app.startForegroundService(i) else app.stopService(i)
        }
    }

    fun readTags(file: File): Tags {
        val r = MediaMetadataRetriever()
        return try {
            r.setDataSource(file.path)
            fun get(k: Int) = r.extractMetadata(k).orEmpty()
            Tags(get(MediaMetadataRetriever.METADATA_KEY_TITLE), get(MediaMetadataRetriever.METADATA_KEY_ARTIST),
                get(MediaMetadataRetriever.METADATA_KEY_ALBUM),
                (get(MediaMetadataRetriever.METADATA_KEY_DURATION).toLongOrNull() ?: 0) / 1000.0, r.embeddedPicture)
        } catch (e: Exception) {
            Tags()
        } finally {
            r.release()
        }
    }

    fun pickFiles(images: Boolean, many: Boolean, onPicked: (List<File>) -> Unit) = picker(images, many, onPicked)
}

class Player(private val onEnd: () -> Unit) {
    private var media: MediaPlayer? = null
    private var ready = false
    private var paused = false
    private var focus: android.media.AudioFocusRequest? = null
    private var noisyOn = false

    /** "pause" for a call or another app, "stop" when another app takes over for good, "resume" when the sound is free again. */
    var onFocus: (String) -> Unit = {}

    /** Off: other apps playing sound do not pause this one. */
    var yields = true

    private val noisy = object : android.content.BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { onFocus("unplug") }
    }

    private fun take() {
        runCatching {
            val am = Platform.app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
            val req = focus ?: android.media.AudioFocusRequest.Builder(android.media.AudioManager.AUDIOFOCUS_GAIN)
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setOnAudioFocusChangeListener { change ->
                    if (!yields) return@setOnAudioFocusChangeListener
                    when (change) {
                        android.media.AudioManager.AUDIOFOCUS_LOSS -> onFocus("stop")
                        android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT -> onFocus("pause")
                        android.media.AudioManager.AUDIOFOCUS_GAIN -> { media?.setVolume(1f, 1f); onFocus("resume") }
                        android.media.AudioManager.AUDIOFOCUS_LOSS_TRANSIENT_CAN_DUCK -> media?.setVolume(0.25f, 0.25f)
                    }
                }.build().also { focus = it }
            am.requestAudioFocus(req)
            if (!noisyOn) {
                noisyOn = true
                Platform.app.registerReceiver(noisy, android.content.IntentFilter(android.media.AudioManager.ACTION_AUDIO_BECOMING_NOISY))
            }
        }
    }

    private fun halt() { ready = false; media?.release(); media = null }

    fun play(source: String, volume: Float, onError: () -> Unit) {
        halt()
        paused = false
        take()
        runCatching {
            media = MediaPlayer().apply {
                setWakeMode(Platform.app, PowerManager.PARTIAL_WAKE_LOCK)
                setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
                if (source.startsWith("file:")) setDataSource(Uri.parse(source).path!!) else setDataSource(source)
                setVolume(volume, volume)
                setOnPreparedListener { ready = true; if (!paused) it.start() }
                setOnCompletionListener { onEnd() }
                setOnErrorListener { _, _, _ -> ready = false; onError(); true }
                prepareAsync()
            }
        }.onFailure { onError() }
    }
    fun pause() { paused = true; if (ready) media?.pause() }
    fun resume() { paused = false; take(); if (ready) media?.start() }
    fun stop() {
        halt()
        runCatching {
            focus?.let { (Platform.app.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager).abandonAudioFocusRequest(it) }
            if (noisyOn) { noisyOn = false; Platform.app.unregisterReceiver(noisy) }
        }
    }
    fun seek(seconds: Double) { if (ready) media?.seekTo((seconds * 1000).toInt()) }
    fun volume(v: Float) { media?.setVolume(v, v) }
    fun position(): Double = if (ready) (media?.currentPosition ?: 0) / 1000.0 else 0.0
    fun duration(): Double = if (ready) (media?.duration ?: 0) / 1000.0 else 0.0
}
