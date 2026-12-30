package knight

import android.app.Application
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.OpenableColumns
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import java.io.File
import kotlin.concurrent.thread

class KnightApp : Application() {
    override fun onCreate() {
        super.onCreate()
        Platform.app = this
        Ytdl.warmUp() // starts yt-dlp in the background so the first download does not wait for it
    }
}

class MainActivity : ComponentActivity() {
    private var onPicked: ((List<File>) -> Unit)? = null

    private val picker = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data ?: return@registerForActivityResult
        val clip = data.clipData
        val uris = if (clip != null) (0 until clip.itemCount).map { clip.getItemAt(it).uri } else listOfNotNull(data.data)
        val callback = onPicked ?: return@registerForActivityResult
        thread {
            val files = uris.mapNotNull(::copy)
            runOnUiThread { callback(files) }
        }
    }

    private fun copy(uri: Uri): File? = runCatching {
        val name = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        } ?: "file"
        val out = File(File(cacheDir, "picked").apply { mkdirs() }, File(name).name)
        contentResolver.openInputStream(uri)!!.use { input -> out.outputStream().use { input.copyTo(it) } }
        out
    }.getOrNull()

    override fun onStop() {
        super.onStop()
        if (!isChangingConfigurations) Back.hidden?.invoke()
    }

    override fun onCreate(state: Bundle?) {
        super.onCreate(state)
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            registerForActivityResult(ActivityResultContracts.RequestPermission()) { }.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        Platform.picker = { images, many, callback ->
            onPicked = callback
            picker.launch(Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE)
                .setType(if (images) "image/*" else "audio/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, many))
        }
        setContent {
            // Back keeps the app, and the music, running.
            BackHandler { if (Back.handler?.invoke() != true) moveTaskToBack(true) }
            App()
        }
    }
}
