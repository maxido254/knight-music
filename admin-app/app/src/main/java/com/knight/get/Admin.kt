package com.knight.get

import android.media.MediaPlayer
import java.io.File
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import org.json.JSONObject

private val player = MediaPlayer()
private var playing = ""
private fun play(f: File) {
    if (playing == f.path) { if (player.isPlaying) player.pause() else player.start(); return }
    player.reset(); player.setDataSource(f.path); player.prepare(); player.start(); playing = f.path
}

@Composable
fun Admin() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var connected by remember { mutableStateOf(Library.cfg != null) }
    var songs by remember { mutableStateOf(Library.saved()) }
    var message by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var filter by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<JSONObject?>(null) }
    val fields = remember { mutableStateListOf("", "", "knight-music", "", "") }

    fun run(work: () -> Unit) {
        busy = true
        message = "Working…"
        scope.launch {
            try {
                songs = withContext(Dispatchers.IO) { work(); Library.songs() }
                connected = true
                message = "${songs.size} songs"
                busy = false
                withContext(Dispatchers.IO) { Library.sync { message = it } }
                message = "${songs.size} songs, all saved"
            } catch (e: Exception) {
                message = if (e is java.net.UnknownHostException) "No internet. Saved songs still play." else e.message ?: "Failed"
            }
            busy = false
        }
    }
    LaunchedEffect(Unit) { if (connected) run {} }

    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (!connected) {
            listOf("Your name", "Cloudflare account ID", "Bucket name", "Access key ID", "Secret access key")
                .forEachIndexed { i, label ->
                    OutlinedTextField(fields[i], { fields[i] = it }, Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(label) },
                        visualTransformation = if (i == 4) PasswordVisualTransformation()
                            else androidx.compose.ui.text.input.VisualTransformation.None)
                }
            Button({
                val v = fields.map { it.trim() }
                run { Library.connect(context, Cfg(v[0], v[1], v[2], v[3], v[4])) }
            }, enabled = !busy && fields.all { it.isNotBlank() }) { Text("Connect") }
            Text(message)
        } else {
            Row {
                Text(message, Modifier.weight(1f))
                TextButton({ run {} }, enabled = !busy) { Text("Refresh") }
                TextButton({ Library.disconnect(context); connected = false; message = "" }) { Text("Disconnect") }
            }
            OutlinedTextField(filter, { filter = it }, Modifier.fillMaxWidth(), label = { Text("Filter songs") })
            LazyColumn {
                items(songs.filter { "${it.optString("title")} ${it.optString("credit")}".contains(filter, true) }) { s ->
                    ListItem(
                        modifier = Modifier.clickable {
                            val f = Library.local(s.optString("file"))
                            if (!f.exists()) message = "Not saved yet"
                            else runCatching { play(f) }.onFailure { playing = ""; message = "Can't play this file" }
                        },
                        headlineContent = { Text(s.optString("title")) },
                        supportingContent = { Text(s.optString("credit").ifEmpty { s.optString("artist") }) },
                        trailingContent = { TextButton({ editing = s }, enabled = !busy) { Text("Edit") } })
                }
            }
        }
    }

    editing?.let { s ->
        var title by remember(s) { mutableStateOf(s.optString("title")) }
        var artists by remember(s) { mutableStateOf(s.optString("credit").ifEmpty { s.optString("artist") }) }
        var sure by remember(s) { mutableStateOf(false) }
        AlertDialog(
            onDismissRequest = { editing = null },
            text = {
                Column {
                    OutlinedTextField(title, { title = it }, label = { Text("Title") })
                    OutlinedTextField(artists, { artists = it }, label = { Text("Artists, separated by commas") })
                    TextButton({
                        if (sure) { editing = null; run { Library.delete(s) } } else sure = true
                    }) { Text(if (sure) "Tap again to delete for everyone" else "Delete song") }
                }
            },
            confirmButton = {
                TextButton({ editing = null; run { Library.edit(s.optString("id"), title, artists) } }) { Text("Save") }
            },
            dismissButton = { TextButton({ editing = null }) { Text("Cancel") } })
    }
}
