package com.knight.get

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
fun TransfersScreen(songs: SongsVm) {
    val grabs = Queue.jobs.filter { it.kind == GRAB }
    val offline = Queue.jobs.filter { it.kind == OFFLINE && !it.done && !it.failed }
    val offlineFailed = Queue.jobs.count { it.kind == OFFLINE && it.failed }
    val waiting = Library.pending
    val context = LocalContext.current

    LazyColumn(
        Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {

        if (waiting > 0) item(key = "staged") {
            Card(Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("$waiting uploaded, waiting to appear in the library", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "Songs are added to the library in groups, so the app does less work. They are added by themselves in about a minute.",
                        style = MaterialTheme.typography.bodySmall)
                    Button({ songs.publishNow() }) { Text("Add now") }
                }
            }
        }

        if (offline.isNotEmpty() || offlineFailed > 0) item(key = "offline") {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    val running = offline.firstOrNull { it.running }
                    Text("Saving songs on this phone: ${offline.size} left", style = MaterialTheme.typography.titleSmall)
                    if (running != null) {
                        Text(running.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                        LinearProgressIndicator(progress = { running.percent / 100f }, Modifier.fillMaxWidth())
                    }
                    if (offlineFailed > 0) Text("$offlineFailed could not be saved. They are tried again later.",
                        style = MaterialTheme.typography.bodySmall)
                    OutlinedButton({ Queue.stopOffline() }) { Text("Stop saving") }
                }
            }
        }

        if (grabs.isNotEmpty()) item(key = "bar") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (grabs.any { it.failed }) OutlinedButton({ Queue.retryFailed(); TransferService.start(context) }) { Text("Retry failed") }
                if (grabs.any { it.done || it.failed }) OutlinedButton({ Queue.clearFinished() }) { Text("Clear finished") }
            }
        }

        if (grabs.isEmpty() && waiting == 0 && offline.isEmpty())
            item(key = "empty") { Text("Nothing is downloading. Songs you find on Find or Web show up here.") }

        items(grabs, key = { it.id }) { w ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(w.title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
                    Text(
                        when {
                            w.done -> "Done"
                            w.failed -> "Failed: ${w.status}"
                            else -> w.status
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (w.failed) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 3, overflow = TextOverflow.Ellipsis)
                    if (w.running && w.percent > 0)
                        LinearProgressIndicator(progress = { w.percent / 100f }, Modifier.fillMaxWidth())
                    else if (w.running) LinearProgressIndicator(Modifier.fillMaxWidth())
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (w.failed) TextButton({ Queue.retry(w.id); TransferService.start(context) }) { Text("Retry") }
                        TextButton({ TransferService.cancel(w.id) }) { Text(if (w.done || w.failed) "Remove" else "Cancel") }
                    }
                }
            }
        }
    }
}
