package com.knight.get

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.json.JSONObject

@Composable
fun SongsScreen(vm: SongsVm, openSettings: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var confirm by remember { mutableStateOf<SongsVm.Row?>(null) }
    val list = rememberLazyListState()
    val context = LocalContext.current

    // Songs saved or sorted by the background jobs appear without asking the bucket again.
    LaunchedEffect(Auto.changes) { vm.reloadIfChanged(Auto.changes) }
    BackHandler(enabled = vm.editing != null || vm.showDupes) {
        if (vm.editing != null) vm.editing = null else vm.showDupes = false
    }

    if (!vm.connected) { ConnectPrompt(openSettings); return }
    vm.editing?.let { SongEditor(vm, it); return }
    if (vm.showDupes) { DupesScreen(vm); return }

    val q = query.trim().lowercase()
    val shown = remember(vm.rows, q) { if (q.isEmpty()) vm.rows else vm.rows.filter { it.hay.contains(q) } }
    val saved = remember(vm.rows, Offline.version) { vm.rows.count { Offline.has(it.song) } }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            query, { query = it },
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
            label = { Text("Search ${vm.rows.size} songs") }, singleLine = true,
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({ vm.saveAllOffline() }) { Text("Save all on phone") }
            if (vm.dupes.isNotEmpty())
                OutlinedButton({ vm.showDupes = true }) { Text("Duplicates (${vm.dupes.size})") }
            OutlinedButton({ Auto.sortAgain(context) }) { Text("Sort genres") }
            OutlinedButton({ vm.refresh() }) { Text("Refresh") }
        }
        val line = listOf(
            "${vm.rows.size} songs, $saved on this phone",
            Auto.status, vm.status).filter { it.isNotEmpty() }.joinToString(" · ")
        Text(line, Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2, overflow = TextOverflow.Ellipsis)
        if (vm.busy) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (vm.rows.isEmpty() && !vm.busy)
            Text("No songs yet. Use Find or Web to add some.", Modifier.padding(16.dp))
        LazyColumn(Modifier.weight(1f), state = list) {
            items(shown, key = { it.id }) { r -> SongRow(vm, r, onDelete = { confirm = r }) }
        }
    }

    confirm?.let { r ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Delete this song?") },
            text = { Text("${r.title}\n\nIt is removed from Knight Music for everyone.") },
            confirmButton = { TextButton({ vm.deleteSongs(listOf(r.song)); confirm = null }) { Text("Delete") } },
            dismissButton = { TextButton({ confirm = null }) { Text("Cancel") } })
    }
}

@Composable
private fun SongRow(vm: SongsVm, r: SongsVm.Row, onDelete: () -> Unit) {
    val onPhone = remember(Offline.version, r.id) { Offline.has(r.song) }
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clickable { vm.play(r) }.padding(start = 16.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.title, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            val genre = r.song.str("category")
            Text(
                if (genre.isEmpty()) r.credit else "${r.credit} · $genre",
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (onPhone) Text("●", color = Gold, style = MaterialTheme.typography.labelSmall)
        Box {
            IconButton({ menu = true }, Modifier.size(44.dp)) { Text("⋮", style = MaterialTheme.typography.titleLarge) }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem({ Text(if (onPhone) "Play" else "Save on phone and play") }, { menu = false; vm.play(r) })
                if (onPhone) DropdownMenuItem({ Text("Remove from phone") }, { menu = false; vm.removeFromPhone(r) })
                else DropdownMenuItem({ Text("Save on phone") }, { menu = false; vm.keepOnPhone(r) })
                DropdownMenuItem({ Text("Edit") }, { menu = false; vm.editing = r.song })
                DropdownMenuItem({ Text("Delete") }, { menu = false; onDelete() })
            }
        }
    }
}

@Composable
private fun ConnectPrompt(openSettings: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center) {
        Text("Connect to Knight Music", style = MaterialTheme.typography.headlineSmall)
        Spacer(Modifier.height(8.dp))
        Text("Enter your storage details once. After that the songs, uploads and genre sorting work from this phone, with no computer needed.")
        Spacer(Modifier.height(16.dp))
        Button(openSettings) { Text("Open Settings") }
    }
}

/**
 * Editing a song. The form scrolls, the buttons stay at the top, and the whole screen is already
 * sitting above the keyboard (see MainActivity), so the field being typed in is never covered.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun SongEditor(vm: SongsVm, song: JSONObject) {
    val id = song.str("id")
    var title by rememberSaveable(id) { mutableStateOf(song.str("title")) }
    var artists by rememberSaveable(id) { mutableStateOf(song.str("credit").ifEmpty { song.str("artist") }) }
    var genre by rememberSaveable(id) { mutableStateOf(if (song.str("catBy") == "admin") song.str("category") else "") }
    var sure by rememberSaveable(id) { mutableStateOf(false) }
    val found = if (song.str("catBy") == "admin") "" else song.str("category")

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ vm.editing = null }) { Text("Cancel") }
            Text("Edit song", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Button({ vm.save(song, title, artists, genre) }, enabled = title.isNotBlank() && artists.isNotBlank()) { Text("Save") }
        }
        HorizontalDivider()
        Column(
            Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedTextField(
                title, { title = it }, Modifier.fillMaxWidth(), label = { Text("Title") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Next))
            OutlinedTextField(
                artists, { artists = it }, Modifier.fillMaxWidth(), label = { Text("Artists, separated by commas") },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (title.isNotBlank() && artists.isNotBlank()) vm.save(song, title, artists, genre) }))
            Text("Genre", style = MaterialTheme.typography.titleSmall)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(genre.isEmpty(), { genre = "" }, label = {
                    Text(if (found.isEmpty()) "Automatic" else "Automatic ($found)")
                })
                Genres.ALL.forEach { g -> FilterChip(genre == g, { genre = g }, label = { Text(g) }) }
            }
            Spacer(Modifier.height(8.dp))
            if (!sure) OutlinedButton({ sure = true }) { Text("Delete this song") }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({ vm.deleteSongs(listOf(song)) }) { Text("Yes, delete it") }
                TextButton({ sure = false }) { Text("No") }
            }
            // Room under the last field, so it can be scrolled clear of the keyboard.
            Spacer(Modifier.height(160.dp))
        }
    }
}

@Composable
private fun DupesScreen(vm: SongsVm) {
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ vm.showDupes = false }) { Text("Back") }
            Text("Duplicates", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        }
        HorizontalDivider()
        if (vm.dupes.isEmpty()) Text("No duplicates.", Modifier.padding(16.dp))
        else {
            Text(
                "Each group is the same song saved more than once. The earliest one is kept.",
                Modifier.padding(16.dp), style = MaterialTheme.typography.bodySmall)
            val extra = vm.dupes.sumOf { it.size - 1 }
            Button({ sure = true }, Modifier.padding(horizontal = 16.dp)) { Text("Delete $extra extra copies") }
        }
        LazyColumn(Modifier.weight(1f).padding(top = 8.dp)) {
            items(vm.dupes, key = { g -> g.first().str("id") }) { g ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    g.forEachIndexed { i, s ->
                        Text(
                            (if (i == 0) "Keep: " else "Extra: ") + s.str("title") + " — " +
                                s.str("credit").ifEmpty { s.str("artist") },
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            color = if (i == 0) Gold else MaterialTheme.colorScheme.onSurface)
                    }
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                }
            }
        }
    }
    if (sure) AlertDialog(
        onDismissRequest = { sure = false },
        title = { Text("Delete the extra copies?") },
        text = { Text("The earliest copy of each song stays. This cannot be undone.") },
        confirmButton = {
            TextButton({
                sure = false
                vm.deleteSongs(vm.dupes.flatMap { it.drop(1) })
                vm.showDupes = false
            }) { Text("Delete") }
        },
        dismissButton = { TextButton({ sure = false }) { Text("Cancel") } })
}
