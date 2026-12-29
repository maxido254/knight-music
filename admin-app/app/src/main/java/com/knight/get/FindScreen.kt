package com.knight.get

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FindScreen(vm: Downloader) {
    val focus = LocalFocusManager.current
    val go = { focus.clearFocus(); vm.search() }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            vm.query, { vm.query = it },
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            label = { Text("Song name or link") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { go() }))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilterChip(vm.audio, { vm.audio = !vm.audio }, label = { Text(if (vm.audio) "Audio" else "Video") })
            FilterChip(vm.soundCloud, { vm.soundCloud = !vm.soundCloud }, label = { Text(if (vm.soundCloud) "SoundCloud" else "YouTube") })
            FilterChip(vm.playlist, { vm.playlist = !vm.playlist }, label = { Text("Playlist") })
            Button(go, enabled = !vm.busy && vm.query.isNotBlank()) { Text("Search") }
        }
        Text(
            vm.status, Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 3, overflow = TextOverflow.Ellipsis)
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        LazyColumn(Modifier.weight(1f)) {
            items(vm.results, key = { it.url }) { item ->
                val on = item.url in vm.picked
                val toggle = { if (on) vm.picked.remove(item.url) else vm.picked.add(item.url); Unit }
                Row(
                    Modifier.fillMaxWidth().clickable { toggle() }.padding(horizontal = 8.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, { toggle() })
                    Column(Modifier.weight(1f)) {
                        Text(item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        val sub = listOf(item.by, if (item.seconds > 0) fmtDur(item.seconds.toDouble()) else "")
                            .filter { it.isNotEmpty() }.joinToString(" · ")
                        if (sub.isNotEmpty()) Text(
                            sub, style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (vm.results.isNotEmpty()) Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({
                if (vm.picked.size == vm.results.size) vm.picked.clear()
                else { vm.picked.clear(); vm.picked.addAll(vm.results.map { it.url }) }
            }) { Text(if (vm.picked.size == vm.results.size) "Select none" else "Select all") }
            Button(
                { vm.download() }, Modifier.weight(1f),
                enabled = vm.picked.isNotEmpty()) { Text("Download ${vm.picked.size}") }
        }
    }
}
