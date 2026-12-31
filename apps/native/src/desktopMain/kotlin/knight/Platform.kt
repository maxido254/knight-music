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
    const val restoresSignIn = false

    const val ringtones = false
    fun cutAudio(src: File, start: Double, end: Double, out: File): String? = "Ringtones are made on the phone"
    fun cutExtension(src: File): String = "m4a"
    fun saveRingtone(file: File, title: String, kind: Int): String = "Ringtones are made on the phone"

    fun vaultSaved(): Boolean = true

    fun loadVault(): String? = runCatching { String(Crypt32Util.cryptUnprotectData(vault.readBytes())) }.getOrNull()

    @Composable
    fun VaultAccess(onGranted: () -> Unit) {}

    fun unmetered() = true

    fun decode(bytes: ByteArray, max: Int = 0): ImageBitmap = org.jetbrains.skia.Image.makeFromEncoded(bytes).toComposeImageBitmap()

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

    /** A plain cover with the artist's initials, for songs that come without a picture. */
    fun generatedCover(artist: String): ByteArray {
        val size = 600
        val out = BufferedImage(size, size, BufferedImage.TYPE_INT_RGB)
        val g = out.createGraphics()
        val hue = ((Names.key(artist).hashCode() and 0x7fffffff) % 360) / 360f
        g.paint = java.awt.GradientPaint(0f, 0f, java.awt.Color.getHSBColor(hue, 0.55f, 0.45f),
            size.toFloat(), size.toFloat(), java.awt.Color.getHSBColor((hue + 0.11f) % 1f, 0.7f, 0.18f))
        g.fillRect(0, 0, size, size)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.color = java.awt.Color.WHITE
        g.font = java.awt.Font("SansSerif", java.awt.Font.BOLD, 220)
        val initials = artist.split(" ").filter { it.isNotEmpty() }.take(2).joinToString("") { it.first().uppercase() }.ifEmpty { "K" }
        g.drawString(initials, (size - g.fontMetrics.stringWidth(initials)) / 2, size / 2 + 75)
        g.dispose()
        return ByteArrayOutputStream().also { ImageIO.write(out, "jpg", it) }.toByteArray()
    }

    /** The phone keeps working in the background while this is on. The computer needs nothing. */
    fun keepAlive(on: Boolean) {}
    fun playService(on: Boolean) {}

    /** Copies a song into the Music folder of this PC. */
    fun exportSong(file: File, name: String): String {
        val dir = File(File(System.getProperty("user.home"), "Music"), "Knight").apply { mkdirs() }
        val out = File(dir, name.replace(Regex("[\\\\/:*?\"<>|]"), "").trim().ifEmpty { "Song" } + "." + file.extension.ifEmpty { "m4a" })
        if (out.exists()) return "Already saved in Music\\Knight"
        return runCatching { file.copyTo(out); "Saved in Music\\Knight" }.getOrDefault("Could not save the song")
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
    var onFocus: (String) -> Unit = {}
    var yields = true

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
