package knight

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import com.sun.jna.platform.win32.Crypt32Util
import javafx.scene.media.Media
import javafx.scene.media.MediaPlayer
import javafx.util.Duration
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.awt.FileDialog
import java.awt.Frame
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import javax.imageio.ImageIO

object Platform {
    private val local = File(System.getenv("LOCALAPPDATA") ?: System.getProperty("user.home"))
    val dataDir = File(local, "KnightAdminData").apply { mkdirs() }

    // Outside the program's own folder, so uninstalling leaves it. Windows encrypts it for this user account.
    private val vault = File(local, "KnightVault/sign-in.bin")

    fun saveVault(text: String?) {
        if (text == null) { vault.delete(); return }
        vault.parentFile.mkdirs()
        vault.writeBytes(Crypt32Util.cryptProtectData(text.toByteArray()))
    }
    fun loadVault(): String? = runCatching { String(Crypt32Util.cryptUnprotectData(vault.readBytes())) }.getOrNull()

    @Composable
    fun VaultAccess(onGranted: () -> Unit) {}

    fun unmetered() = true

    fun decode(bytes: ByteArray): ImageBitmap = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()

    fun shrink(bytes: ByteArray): ByteArray? {
        val src = ImageIO.read(ByteArrayInputStream(bytes)) ?: return null
        val side = minOf(src.width, src.height)
        val size = minOf(600, side)
        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        val x = (src.width - side) / 2
        val y = (src.height - side) / 2
        g.drawImage(src, 0, 0, size, size, x, y, x + side, y + side, null)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(out, "jpg", it) }.toByteArray()
    }

    fun readTags(file: File): Tags = runCatching {
        val a = AudioFileIO.read(file)
        val t = a.tag
        Tags(t?.getFirst(FieldKey.TITLE).orEmpty(), t?.getFirst(FieldKey.ARTIST).orEmpty(), t?.getFirst(FieldKey.ALBUM).orEmpty(),
            a.audioHeader.trackLength.toDouble(), t?.firstArtwork?.binaryData)
    }.getOrDefault(Tags())

    fun pickFiles(images: Boolean, many: Boolean, onPicked: (List<File>) -> Unit) {
        val d = FileDialog(null as Frame?, if (images) "Choose a picture" else "Choose music", FileDialog.LOAD)
        d.isMultipleMode = many
        d.file = (if (images) listOf("jpg", "jpeg", "png", "webp") else AUDIO).joinToString(";") { "*.$it" }
        d.isVisible = true
        if (d.files.isNotEmpty()) onPicked(d.files.toList())
    }
}

class Player(private val onEnd: () -> Unit) {
    private var media: MediaPlayer? = null

    init {
        javafx.application.Platform.setImplicitExit(false)
        runCatching { javafx.application.Platform.startup {} }
    }

    private fun fx(block: () -> Unit) = javafx.application.Platform.runLater(block)
    private fun ui(block: () -> Unit) = javax.swing.SwingUtilities.invokeLater(block)

    fun play(source: String, volume: Float, onError: () -> Unit) = fx {
        media?.dispose()
        media = runCatching {
            MediaPlayer(Media(source)).apply {
                this.volume = volume.toDouble()
                setOnEndOfMedia { ui(onEnd) }
                setOnError { ui(onError) }
                play()
            }
        }.getOrElse { ui(onError); null }
    }
    fun pause() = fx { media?.pause() }
    fun resume() = fx { media?.play() }
    fun stop() = fx { media?.dispose(); media = null }
    fun seek(seconds: Double) = fx { media?.seek(Duration.seconds(seconds)) }
    fun volume(v: Float) = fx { media?.volume = v.toDouble() }
    fun position(): Double = media?.currentTime?.toSeconds()?.takeIf { it.isFinite() } ?: 0.0
    fun duration(): Double = media?.totalDuration?.toSeconds()?.takeIf { it.isFinite() } ?: 0.0
}
