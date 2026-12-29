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

    fun loadVault(): String? = sequenceOf(inner, vault).firstNotNullOfOrNull { f ->
        runCatching {
            val b = f.readBytes()
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, b, 0, 12)) }
            String(c.doFinal(b, 12, b.size - 12))
        }.getOrNull()
    }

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

    fun decode(bytes: ByteArray): ImageBitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size).asImageBitmap()

    fun shrink(bytes: ByteArray): ByteArray? {
        val src = BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null
        val side = minOf(src.width, src.height)
        val square = Bitmap.createBitmap(src, (src.width - side) / 2, (src.height - side) / 2, side, side)
        val out = Bitmap.createScaledBitmap(square, minOf(600, side), minOf(600, side), true)
        return ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.JPEG, 86, it) }.toByteArray()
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

    fun play(source: String, volume: Float, onError: () -> Unit) {
        stop()
        paused = false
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
    fun resume() { paused = false; if (ready) media?.start() }
    fun stop() { ready = false; media?.release(); media = null }
    fun seek(seconds: Double) { if (ready) media?.seekTo((seconds * 1000).toInt()) }
    fun volume(v: Float) { media?.setVolume(v, v) }
    fun position(): Double = if (ready) (media?.currentPosition ?: 0) / 1000.0 else 0.0
    fun duration(): Double = if (ready) (media?.duration ?: 0) / 1000.0 else 0.0
}
