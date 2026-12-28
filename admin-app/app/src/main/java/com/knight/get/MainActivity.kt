package com.knight.get

import android.content.Intent
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    private val vm: Downloader by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) shared(intent)
        val colors = darkColorScheme(
            primary = Color(0xFFB99CFF), onPrimary = Color(0xFF22104A),
            background = Color(0xFF17131F), surface = Color(0xFF17131F))
        setContent {
            MaterialTheme(colors) { Surface(Modifier.fillMaxSize()) { Home(vm) } }
            LaunchedEffect(vm.downloading) {
                if (vm.downloading) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shared(intent)
    }

    private fun shared(intent: Intent) {
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { vm.query = it }
    }
}

@Composable
fun Screen(vm: Downloader) = Column(
    Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("Knight Admin", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
        TextButton(vm::update, enabled = !vm.busy) { Text("Update yt-dlp") }
    }
    OutlinedTextField(
        vm.query, { vm.query = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text("Song name or link") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { vm.search() }))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilterChip(vm.audio, { vm.audio = !vm.audio }, { Text(if (vm.audio) "Audio" else "Video") })
        FilterChip(vm.soundCloud, { vm.soundCloud = !vm.soundCloud },
            { Text(if (vm.soundCloud) "SoundCloud" else "YouTube") })
        FilterChip(vm.playlist, { vm.playlist = !vm.playlist }, { Text("Whole playlist") })
    }
    Button(vm::search, Modifier.fillMaxWidth(), enabled = !vm.busy) { Text("Search") }
    if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
    Text(vm.status, style = MaterialTheme.typography.bodySmall)
    LazyColumn(Modifier.weight(1f)) {
        items(vm.results, key = { it.url }) { item ->
            val on = item.url in vm.picked
            val toggle = { if (on) vm.picked.remove(item.url) else vm.picked.add(item.url); Unit }
            ListItem(
                headlineContent = { Text(item.title, maxLines = 2) },
                supportingContent = {
                    val time = if (item.seconds > 0) "%d:%02d".format(item.seconds / 60, item.seconds % 60) else ""
                    Text(vm.progress[item.url] ?: "${item.by}  $time".trim())
                },
                leadingContent = { Checkbox(on, { toggle() }) },
                modifier = Modifier.clickable { toggle() })
        }
    }
    if (vm.results.isNotEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton({
            val all = vm.results.map { it.url }
            val full = vm.picked.size == all.size
            vm.picked.clear()
            if (!full) vm.picked.addAll(all)
        }) { Text("Select all") }
        Button(vm::download, Modifier.weight(1f), enabled = vm.picked.isNotEmpty()) {
            Text("Download ${vm.picked.size}")
        }
    }
}
