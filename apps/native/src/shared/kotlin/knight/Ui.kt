package knight

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Lets the phone's Back button close the panel that is open. */
object Back { var handler: (() -> Boolean)? = null; var hidden: (() -> Unit)? = null }

val Purple = Color(0xFF9B4DFF)
private val Bg = Color(0xFF0F0F12)
private val Panel = Color(0xFF1A1A1F)
private val Panel2 = Color(0xFF23232A)
private val Line = Color(0xFF2D2D36)
private val Mute = Color(0xFF9A9AA6)
private val Red = Color(0xFFFF5D6C)

private enum class Tab(val label: String, val icon: ImageVector) {
    Upload("Upload", Icons.Filled.CloudUpload), Download("Download", Icons.Filled.Download),
    Songs("Songs", Icons.Filled.MusicNote), Artists("Artists", Icons.Filled.Person), Updates("Settings", Icons.Filled.Settings)
}

private fun time(s: Double) = "%d:%02d".format(s.toInt() / 60, s.toInt() % 60)
private fun size(b: Long) = if (b >= 1L shl 30) "%.2f GB".format(b / 1073741824.0) else "%.1f MB".format(b / 1048576.0)

@Composable
fun App() {
    val scope = rememberCoroutineScope()
    val m = remember { Model(scope) }
    var tab by remember { mutableStateOf(Tab.Songs) }
    var connecting by remember { mutableStateOf(!m.cfg.ready) }
    var filter by remember { mutableStateOf("") }

    val colors = darkColorScheme(primary = Purple, onPrimary = Color.White, secondaryContainer = Purple.copy(alpha = .28f),
        background = Bg, surface = Panel, surfaceVariant = Panel2, onBackground = Color(0xFFF4F4F6), onSurface = Color(0xFFF4F4F6),
        onSurfaceVariant = Mute, outline = Line, surfaceContainer = Panel, surfaceContainerHigh = Panel2, surfaceContainerHighest = Panel2)
    // Android's Back button closes an open panel before it minimizes the app.
    SideEffect {
        Back.hidden = { m.hidden() }
        Back.handler = {
            when {
                m.welcome.isNotEmpty() -> { m.welcome = ""; true }
                m.ringing != null -> { m.ringing = null; true }
                m.editing != null -> { m.editing = null; true }
                m.showDupes -> { m.showDupes = false; true }
                connecting && m.cfg.ready -> { connecting = false; true }
                else -> false
            }
        }
    }
    MaterialTheme(colorScheme = colors) {
        Surface(Modifier.fillMaxSize(), color = Bg) {
          Box(Modifier.fillMaxSize()) {
            BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
                val wide = maxWidth >= 720.dp
                Column {
                    Header(m, tab, wide, { tab = it }) { connecting = true }
                    HorizontalDivider(color = Line)
                    Box(Modifier.weight(1f).fillMaxWidth(), Alignment.TopCenter) {
                        Column(Modifier.widthIn(max = 980.dp).fillMaxSize().padding(horizontal = if (wide) 20.dp else 12.dp, vertical = 12.dp)) {
                            Text(tab.label, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(10.dp))
                            when (tab) {
                                Tab.Songs -> Songs(m, filter, wide) { filter = it }
                                Tab.Artists -> Artists(m) { filter = it; tab = Tab.Songs }
                                Tab.Upload -> Upload(m)
                                Tab.Download -> Downloads(m) { tab = Tab.Upload }
                                Tab.Updates -> Settings(m)
                            }
                        }
                        if (m.message.isNotEmpty()) Text(m.message, Modifier.align(Alignment.BottomEnd).padding(16.dp)
                            .clip(RoundedCornerShape(10.dp)).background(Panel2).border(1.dp, Purple, RoundedCornerShape(10.dp)).padding(14.dp, 10.dp))
                    }
                    if (m.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                    m.playing?.let { PlayerBar(m, it, wide) }
                    if (!wide) NavigationBar(containerColor = Panel) {
                        Tab.entries.forEach {
                            NavigationBarItem(tab == it, { tab = it }, { Icon(it.icon, it.label) }, label = { Text(it.label, fontSize = 11.sp, maxLines = 1) })
                        }
                    }
                }
            }
            // Full-screen panels sit above the tabs and rise above the keyboard, so what is being typed is never covered.
            m.editing?.let { Edit(m, it) { m.editing = null } }
            m.ringing?.let { RingtoneMaker(m, it) { m.ringing = null } }
            if (m.showDupes) Dupes(m)
            if (connecting) Connect(m) { connecting = false }
            if (m.welcome.isNotEmpty() && !connecting) Welcome(m.cfg.name, m.welcome == "back") { m.welcome = "" }
            // Asked once: lets this phone keep the sign-in outside the app, so a reinstall signs in by itself.
            val askVault = remember { m.cfg.ready && !Platform.vaultSaved() && !java.io.File(Platform.dataDir, "vault-asked").exists() }
            if (askVault) {
                LaunchedEffect(Unit) { runCatching { java.io.File(Platform.dataDir, "vault-asked").writeText("1") } }
                Platform.VaultAccess { m.backupSignIn() }
            }
          }
        }
    }
}

@Composable
private fun Header(m: Model, tab: Tab, wide: Boolean, onTab: (Tab) -> Unit, onConnect: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp)).background(Purple), Alignment.Center) {
            Text("K", fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold, fontSize = 24.sp, color = Color.White)
        }
        Column(Modifier.padding(start = 10.dp, end = 18.dp)) {
            Text("K-night", fontWeight = FontWeight.Bold)
            Text("Music admin", color = Mute, fontSize = 12.sp)
        }
        if (wide) Tab.entries.forEach {
            TextButton({ onTab(it) }, shape = RoundedCornerShape(10.dp), colors = ButtonDefaults.textButtonColors(
                containerColor = if (tab == it) Panel2 else Color.Transparent, contentColor = if (tab == it) Color.White else Mute)) {
                Text(it.label, maxLines = 1)
            }
        }
        Spacer(Modifier.weight(1f))
        if (m.cfg.ready) Column(Modifier.padding(end = 10.dp).widthIn(max = 260.dp), horizontalAlignment = Alignment.End) {
            val artists = remember(m.lib) { m.lib.songs.flatMap { it.artists }.distinctBy(::nameKey).size }
            val used = m.used
            Text("${m.lib.songs.size} songs · $artists artists" + if (used != null && wide) " · ${size(used)} of 10 GB" else "",
                color = Mute, fontSize = 11.sp, maxLines = 1)
            if (used != null) LinearProgressIndicator({ (used / 10737418240f).coerceIn(0f, 1f) }, Modifier.padding(top = 3.dp).width(140.dp))
            if (wide && m.cfg.name.isNotBlank()) Text("Welcome, admin ${m.cfg.name}", fontSize = 12.sp, maxLines = 1)
        }
        Quiet(if (m.cfg.ready) "Disconnect" else "Connect") { if (m.cfg.ready) m.disconnect() else onConnect() }
    }
}

@Composable
private fun Quiet(text: String, enabled: Boolean = true, color: Color = Color(0xFFF4F4F6), onClick: () -> Unit) =
    OutlinedButton(onClick, enabled = enabled, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, Line),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = Panel2, contentColor = color),
        contentPadding = PaddingValues(horizontal = 12.dp)) { Text(text, maxLines = 1) }

@Composable
private fun Field(label: String, value: String, modifier: Modifier = Modifier.fillMaxWidth(), secret: Boolean = false, onChange: (String) -> Unit) =
    OutlinedTextField(value, onChange, modifier, label = { Text(label) }, singleLine = true, shape = RoundedCornerShape(10.dp),
        visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None)

@Composable
private fun Check(label: String, on: Boolean, onChange: (Boolean) -> Unit) =
    Row(Modifier.clickable { onChange(!on) }, verticalAlignment = Alignment.CenterVertically) { Checkbox(on, onChange); Text(label) }

/** A cover, taken from the saved copy when there is one. */
@Composable
private fun Cover(m: Model, path: String, modifier: Modifier, shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(8.dp)) {
    val image by produceState<ImageBitmap?>(Thumbs.get(path), path) {
        value = Thumbs.get(path)
        if (value == null && path.isNotEmpty()) value = withContext(Dispatchers.IO) {
            Cache.get(m.cfg.publicUrl, path)?.let { f -> runCatching { Platform.decode(f.readBytes(), 240) }.getOrNull() }
        }?.also { Thumbs.put(path, it) }
    }
    Box(modifier.clip(shape).background(Panel2), Alignment.Center) {
        val i = image
        if (i != null) Image(i, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) else Icon(Icons.Filled.MusicNote, null, tint = Mute)
    }
}

@Composable
private fun Title(text: String) = Text(text, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
private fun Sub(text: String) = Text(text, color = Mute, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)

/** Small decoded covers kept in memory, so scrolling the list does not decode pictures again. */
private object Thumbs {
    private val map = object : LinkedHashMap<String, ImageBitmap>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, ImageBitmap>?) = size > 120
    }
    @Synchronized fun get(path: String): ImageBitmap? = map[path]
    @Synchronized fun put(path: String, image: ImageBitmap) { map[path] = image }
}

private fun dupeGroups(songs: List<Song>): List<List<Song>> {
    val by = LinkedHashMap<String, MutableList<Song>>()
    for (s in songs) {
        val k = Names.songKey(s.title, s.artists.firstOrNull().orEmpty())
        if (k.isNotEmpty()) by.getOrPut(k) { mutableListOf() }.add(s)
    }
    return by.values.filter { it.size > 1 }.map { g -> g.sortedBy { it.addedAt } }
}

private val card = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Panel).border(1.dp, Line, RoundedCornerShape(16.dp))

@Composable
private fun ColumnScope.Songs(m: Model, filter: String, wide: Boolean, onFilter: (String) -> Unit) {
    var deleting by remember { mutableStateOf<Song?>(null) }
    val dates = remember { SimpleDateFormat("MMM d, yyyy", Locale.getDefault()) }
    // The text to search is worked out once per library, not on every key press.
    // It is built in the background, so opening the app never waits for it. Until it is ready, search reads the plain text.
    val hay by produceState<List<String>?>(null, m.lib) {
        value = null
        value = withContext(Dispatchers.Default) { m.lib.songs.map { nameKey("${it.title} ${it.credit} ${it.album}") } }
    }
    val list = remember(m.lib, filter, hay) {
        val q = nameKey(filter)
        val index = hay
        if (q.isEmpty()) m.lib.songs
        else if (index != null && index.size == m.lib.songs.size) m.lib.songs.filterIndexed { i, _ -> q in index[i] }
        else { val plain = filter.trim().lowercase(); m.lib.songs.filter { plain in "${it.title} ${it.credit} ${it.album}".lowercase() } }
    }
    val dupes = remember(m.lib) { dupeGroups(m.lib.songs) }
    Field("Search songs, artists, albums", filter, onChange = onFilter)
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        if (dupes.isNotEmpty()) Quiet("Duplicates (${dupes.size})") { m.showDupes = true }
        Quiet("Sort genres and pictures", m.cfg.ready) { Auto.again(m.hub) }
    }
    if (Auto.status.isNotEmpty()) Sub(Auto.status)
    Spacer(Modifier.height(8.dp))
    if (list.isEmpty()) Sub("No songs yet.")
    else LazyColumn(card.weight(1f), contentPadding = PaddingValues(horizontal = 12.dp)) {
        items(list, key = { it.id }) { s ->
            val current = m.playing?.id == s.id
            Row(Modifier.fillMaxWidth().clickable { if (current) m.toggle() else m.play(s, list) }.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Cover(m, s.cover, Modifier.size(48.dp))
                if (wide) FilledIconButton({ if (current) m.toggle() else m.play(s, list) }, Modifier.padding(start = 10.dp)) {
                    Icon(if (current && m.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play")
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(s.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, color = if (current) Purple else Color.Unspecified)
                    Sub("${s.credit} · ${time(s.duration)} · ${size(s.size)}")
                    if (wide) Sub("Added ${dates.format(Date(s.addedAt))}" + (if (s.addedBy.isNotEmpty()) " by ${s.addedBy}" else "") +
                        (if (s.genre.isNotEmpty()) " · ${s.genre}" else ""))
                }
                if (wide) { Quiet("Edit") { m.editing = s }; Spacer(Modifier.width(8.dp)); Quiet("Save") { m.saveToPhone(s) }; Spacer(Modifier.width(8.dp)); Quiet("Delete", color = Red) { deleting = s } }
                else Box {
                    var open by remember { mutableStateOf(false) }
                    IconButton({ open = true }) { Icon(Icons.Filled.MoreVert, "More") }
                    DropdownMenu(open, { open = false }) {
                        DropdownMenuItem({ Text("Edit") }, { open = false; m.editing = s })
                        DropdownMenuItem({ Text("Save to phone") }, { open = false; m.saveToPhone(s) })
                        if (Platform.ringtones) DropdownMenuItem({ Text("Make ringtone") }, { open = false; m.ringing = s })
                        DropdownMenuItem({ Text("Delete", color = Red) }, { open = false; deleting = s })
                    }
                }
            }
            HorizontalDivider(color = Line)
        }
    }
    deleting?.let { s ->
        AlertDialog({ deleting = null }, title = { Text("Delete song?") }, text = { Text("\"${s.title}\" disappears from the app.") },
            confirmButton = { TextButton({ m.delete(s); deleting = null }) { Text("Delete", color = Red) } },
            dismissButton = { TextButton({ deleting = null }) { Text("Cancel") } })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Edit(m: Model, s: Song, close: () -> Unit) {
    var title by remember(s.id) { mutableStateOf(s.title) }
    var artists by remember(s.id) { mutableStateOf(s.credit) }
    var album by remember(s.id) { mutableStateOf(s.album) }
    var genre by remember(s.id) { mutableStateOf(if (s.genreBy == "admin") s.genre else "") }
    var picture by remember(s.id) { mutableStateOf<java.io.File?>(null) }
    Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(close) { Text("Cancel") }
            Text("Edit song", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            Button({ m.edit(s, title, artists, album, genre, picture, close) }, enabled = !m.busy && title.isNotBlank()) { Text("Save") }
        }
        HorizontalDivider(color = Line)
        // The buttons stay at the top and this part scrolls, with room under the last box for the keyboard.
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(m, s.cover, Modifier.size(72.dp)); Spacer(Modifier.width(12.dp))
                Quiet(if (picture == null) "Choose thumbnail" else "Thumbnail ✓") { Platform.pickFiles(true, false) { picture = it.firstOrNull() } }
            }
            Field("Title", title) { title = it }
            Field("Artists (separate with commas)", artists) { artists = it }
            Field("Album", album) { album = it }
            Text("Genre", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(genre.isEmpty(), { genre = "" }, label = {
                    Text(if (s.genre.isEmpty() || s.genreBy == "admin") "Automatic" else "Automatic (${s.genre})")
                })
                Genres.ALL.forEach { g -> FilterChip(genre == g, { genre = g }, label = { Text(g) }) }
            }
            Spacer(Modifier.height(160.dp))
        }
    }
}

@Composable
private fun Dupes(m: Model) {
    val groups = remember(m.lib) { dupeGroups(m.lib.songs) }
    var sure by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton({ m.showDupes = false }) { Text("Back") }
            Text("Duplicates", Modifier.weight(1f), fontWeight = FontWeight.Bold)
        }
        HorizontalDivider(color = Line)
        if (groups.isEmpty()) Text("No duplicates.", Modifier.padding(16.dp))
        else {
            Sub("Each group is the same song saved more than once. The earliest one is kept.")
            Button({ sure = true }, Modifier.padding(16.dp), enabled = !m.busy) { Text("Delete ${groups.sumOf { it.size - 1 }} extra copies") }
        }
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp)) {
            items(groups, key = { it.first().id }) { g ->
                Column(Modifier.padding(vertical = 8.dp)) {
                    g.forEachIndexed { i, s ->
                        Text((if (i == 0) "Keep: " else "Extra: ") + s.title + " — " + s.credit, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, color = if (i == 0) Purple else Color.Unspecified)
                    }
                }
                HorizontalDivider(color = Line)
            }
        }
    }
    if (sure) AlertDialog({ sure = false }, title = { Text("Delete the extra copies?") },
        text = { Text("The earliest copy of each song stays. This cannot be undone.") },
        confirmButton = { TextButton({ sure = false; m.deleteMany(groups.flatMap { it.drop(1) }); m.showDupes = false }) { Text("Delete", color = Red) } },
        dismissButton = { TextButton({ sure = false }) { Text("Cancel") } })
}

@Composable
private fun ColumnScope.Artists(m: Model, open: (String) -> Unit) {
    val groups = remember(m.lib) {
        m.lib.songs.flatMap { s -> s.artists.map { it to s } }.groupBy { nameKey(it.first) }.values.sortedBy { it[0].first.lowercase() }
    }
    LazyVerticalGrid(GridCells.Adaptive(150.dp), Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items(groups) { g ->
            val name = g[0].first
            Column(card.clickable { open(name) }.padding(12.dp)) {
                Cover(m, m.lib.artistImages[nameKey(name)] ?: g.firstOrNull { it.second.cover.isNotEmpty() }?.second?.cover.orEmpty(),
                    Modifier.fillMaxWidth().aspectRatio(1f), CircleShape)
                Spacer(Modifier.height(8.dp))
                Title(name)
                Sub("${g.size} song${if (g.size == 1) "" else "s"}")
                Spacer(Modifier.height(8.dp))
                Quiet("Change picture") { Platform.pickFiles(true, false) { f -> f.firstOrNull()?.let { m.artistPicture(name, it) } } }
            }
        }
    }
}

@Composable
private fun ColumnScope.Upload(m: Model) {
    Box(card.clickable { Platform.pickFiles(false, true) { m.add(it) } }.padding(32.dp), Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Icon(Icons.Filled.CloudUpload, null, Modifier.size(40.dp), tint = Purple)
            Text("Choose music files", fontWeight = FontWeight.Bold)
        }
    }
    Spacer(Modifier.height(10.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        val ready = m.queue.count { it.status == "Ready" || it.status == "Failed" }
        Button({ m.publish() }, enabled = ready > 0 && !m.busy && m.cfg.ready) { Text("Publish $ready") }
        Quiet("Clear", !m.busy) { m.queue.clear() }
    }
    Spacer(Modifier.height(10.dp))
    LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(m.queue) { p ->
            Column(card.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (p.status == "Ready") {
                    Field("Song name", p.title) { p.title = it }
                    Field("Artists, separated by commas", p.artists) { p.artists = it }
                } else Title(p.title)
                Sub("${p.status} · ${size(p.bytes)}")
            }
        }
    }
}

@Composable
private fun ColumnScope.Downloads(m: Model, sent: () -> Unit) {
    var server by remember { mutableStateOf(m.cfg.dlServer) }
    var password by remember { mutableStateOf(m.cfg.dlPassword) }
    var query by remember { mutableStateOf("") }
    var cloud by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(!Ytdl.available && m.cfg.dlServer.isEmpty()) }
    Field("Song name or link", query) { query = it }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Button({ m.search(server, password, query, if (cloud) "soundcloud" else "youtube") }, enabled = query.isNotBlank() && !m.busy) { Text("Search") }
        Quiet(if (cloud) "SoundCloud" else "YouTube") { cloud = !cloud }
        Quiet("Server") { settings = !settings }
    }
    if (settings) {
        if (Ytdl.available) Text("Optional. When the laptop server answers it is used, and when it does not this phone downloads by itself.", color = Mute, fontSize = 12.sp)
        Field("Laptop server address", server) { server = it }
        Field("Downloader password", password, secret = true) { password = it }
    }
    LazyColumn(Modifier.weight(1f)) {
        items(m.results) { r ->
            Row(Modifier.fillMaxWidth().clickable { r.picked = !r.picked }, verticalAlignment = Alignment.CenterVertically) {
                Checkbox(r.picked, { r.picked = it })
                Column { Title(r.title); Sub(r.status.ifEmpty { r.by }) }
            }
        }
    }
    val n = m.results.count { it.picked }
    if (n > 0) Button({ m.download(sent) }, enabled = !m.busy) { Text("Download selected ($n)") }
}

@Composable
private fun Settings(m: Model) {
    LaunchedEffect(m.lib, m.keepAll) { m.measureSaved() }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (Platform.ringtones) Column(card.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Playing music", fontWeight = FontWeight.Bold)
            Check("Play in the background", m.background) { m.chooseBackground(it) }
            Sub(if (m.background) "The music keeps playing when you leave the app or the screen turns off."
                else "The music pauses when you leave the app or the screen turns off.")
            Check("Pause when another app plays", m.yields) { m.chooseYields(it) }
            Sub(if (m.yields) "A call, a video or another music app pauses this one, and it carries on afterwards when it can."
                else "This app keeps playing even when another app is making sound. Unplugging headphones still pauses it.")
        }
        Column(card.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("On this phone", fontWeight = FontWeight.Bold)
            Check("Save all songs on this phone", m.keepAll) { m.saveAll(it) }
            Sub(if (m.keepAll) "Every song is downloaded on Wi-Fi, so everything plays with no internet."
                else "Only songs you play are kept. Turn this on to download the whole library.")
            Sub("${m.savedCount} songs saved, ${size(m.savedBytes)}")
            if (m.savedCount > 0) Quiet("Free up space") { m.clearSaved() }
        }
        Updates(m)
    }
}

@Composable
private fun Updates(m: Model) {
    var loaded by remember { mutableStateOf(false) }
    var min by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }
    var auto by remember { mutableStateOf(false) }
    var legacy by remember { mutableStateOf(true) }
    LaunchedEffect(m.cfg) {
        if (m.cfg.ready) m.loadRules {
            min = it.optString("minVersion"); note = it.optString("message"); auto = it.optBoolean("auto")
            legacy = it.optBoolean("legacy", true); loaded = true
        }
    }
    Column(card.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Field("Lowest version allowed", min) { min = it }
        Field("Message", note) { note = it }
        Check("Switch off older versions when I release a new one", auto) { auto = it }
        Check("Let version 1.0.0.0.1 (the first app) play the music", legacy) { legacy = it }
        Button({ m.saveRules(min.trim(), note.trim(), auto, legacy) }, enabled = loaded && !m.busy) { Text("Save") }
    }
}

@Composable
private fun PlayerBar(m: Model, s: Song, wide: Boolean) {
    var drag by remember { mutableStateOf<Float?>(null) }
    val total = m.length.takeIf { it > 0 } ?: s.duration

    @Composable
    fun toggleIcon(on: Boolean, icon: ImageVector, name: String, click: () -> Unit) =
        IconButton(click) { Icon(icon, name, tint = if (on) Purple else Mute) }

    @Composable
    fun controls() = Row(verticalAlignment = Alignment.CenterVertically) {
        toggleIcon(m.shuffle, Icons.Filled.Shuffle, "Shuffle") { m.shuffle = !m.shuffle }
        IconButton({ m.next(-1) }) { Icon(Icons.Filled.SkipPrevious, "Previous") }
        FilledIconButton({ m.toggle() }) { Icon(if (m.isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow, "Play or pause") }
        IconButton({ m.next(1) }) { Icon(Icons.Filled.SkipNext, "Next") }
        toggleIcon(m.repeat, Icons.Filled.Repeat, "Repeat") { m.repeat = !m.repeat }
    }

    @Composable
    fun seek() = Row(verticalAlignment = Alignment.CenterVertically) {
        val at = drag?.let { it * total } ?: m.position
        Sub(time(at))
        Slider(drag ?: if (total > 0) (m.position / total).toFloat().coerceIn(0f, 1f) else 0f, { drag = it },
            Modifier.weight(1f).height(24.dp).padding(horizontal = 8.dp),
            onValueChangeFinished = { drag?.let { m.seek(it * total) }; drag = null })
        Sub(time(total))
    }

    @Composable
    fun now(modifier: Modifier) = Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Cover(m, s.cover, Modifier.size(52.dp))
        Column(Modifier.padding(start = 10.dp)) { Title(s.title); Sub(s.credit) }
    }

    Surface(color = Color.Black) {
        if (wide) Row(Modifier.fillMaxWidth().padding(14.dp, 8.dp), verticalAlignment = Alignment.CenterVertically) {
            now(Modifier.weight(1f))
            Column(Modifier.weight(1.6f), horizontalAlignment = Alignment.CenterHorizontally) { controls(); seek() }
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.VolumeUp, "Volume", tint = Mute)
                Slider(m.volume, { m.setLoudness(it) }, Modifier.width(120.dp).padding(start = 8.dp))
            }
        } else Column(Modifier.fillMaxWidth().padding(12.dp, 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            now(Modifier.fillMaxWidth()); seek(); controls()
        }
    }
}

/** "Welcome back, admin NAME" with a winking face, or "Welcome NAME" with a party after a new sign-in. Tap to skip. */
@Composable
private fun Welcome(name: String, back: Boolean, done: () -> Unit) {
    val who = name.trim().ifEmpty { "admin" }
    // A few friends get their own greeting, whatever the capital letters.
    val friend = when (name.trim().lowercase()) { "shii" -> "Max"; "neo", "eve" -> "Izooh"; else -> null }
    var wink by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) { delay(if (friend != null) 3600 else if (back) 2600 else 3000); done() }
    LaunchedEffect(Unit) { while (true) { delay(450); wink = !wink; step++ } }
    val loop = rememberInfiniteTransition()
    val bounce by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(700, easing = FastOutSlowInEasing), RepeatMode.Reverse))
    val rise by loop.animateFloat(0f, 1f, infiniteRepeatable(tween(1800, easing = LinearEasing)))
    val appear = remember { Animatable(0f) }
    LaunchedEffect(Unit) { appear.animateTo(1f, spring(dampingRatio = 0.45f, stiffness = 180f)) }
    Box(Modifier.fillMaxSize().background(Bg).clickable(MutableInteractionSource(), null) { done() }, Alignment.Center) {
        if (!back || friend != null) repeat(if (friend != null) 12 else 8) { i ->
            val bits = if (friend != null) listOf("💕", "😘", "💋", "😂") else listOf("✨", "🎉")
            Text(bits[i % bits.size], fontSize = 26.sp, modifier = Modifier.graphicsLayer {
                val n = if (friend != null) 12f else 8f
                val p = (rise + i / n) % 1f
                translationY = 120f - 620f * p
                translationX = (i - (n - 1) / 2f) * (if (friend != null) 60f else 85f)
                alpha = (1f - p) * appear.value.coerceIn(0f, 1f)
            })
        }
        Column(Modifier.graphicsLayer {
            scaleX = appear.value; scaleY = appear.value; alpha = appear.value.coerceIn(0f, 1f)
        }, horizontalAlignment = Alignment.CenterHorizontally) {
            val face = when {
                friend != null -> listOf("😘", "😏", "😍", "😉")[step % 4]
                back -> if (wink) "😉" else "😊"
                else -> "🎉"
            }
            Text(face, fontSize = 88.sp, modifier = Modifier.graphicsLayer {
                translationY = -28f * bounce
                rotationZ = if (friend != null) (if (wink) -14f else 14f) else if (back && wink) -8f else 0f
                if (friend != null) { scaleX = 1f + 0.12f * bounce; scaleY = 1f + 0.12f * bounce }
            })
            Spacer(Modifier.height(10.dp))
            if (friend != null) {
                Text("$friend says hi 😂", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Purple, modifier = Modifier.graphicsLayer {
                    scaleX = 1f + 0.06f * bounce; scaleY = 1f + 0.06f * bounce
                })
                Spacer(Modifier.height(6.dp))
                Text(if (back) "Welcome back, admin $who" else "Welcome, $who", fontSize = 16.sp, color = Mute)
            } else {
                Text(if (back) "Welcome back," else "Welcome,", fontSize = 20.sp, color = Mute)
                Text(if (back) "admin $who" else who, fontSize = 32.sp, fontWeight = FontWeight.Bold, color = Purple)
            }
        }
    }
}

@Composable
private fun Connect(m: Model, close: () -> Unit) {
    var c by remember { mutableStateOf(m.cfg) }
    // On a reinstall the saved sign-in is looked for first, so the empty form is not flashed at the person.
    var looking by remember { mutableStateOf(Platform.restoresSignIn) }
    LaunchedEffect(Unit) { delay(6000); looking = false }
    // A sign-in saved by an earlier install is picked up once storage access is allowed.
    Platform.VaultAccess {
        val saved = Config.load()
        if (saved.ready) m.connect(saved, close, restored = true) else looking = false
    }
    if (looking) {
        Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding().padding(24.dp),
            verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Looking for your saved sign-in…", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Sub("If this is the first time on this phone, it will ask to enter your details.")
            Spacer(Modifier.height(12.dp))
            TextButton({ looking = false }) { Text("Enter details instead") }
        }
        return
    }
    Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(close) { Text("Cancel") }
            Text("Connect your R2 bucket", Modifier.weight(1f), fontWeight = FontWeight.Bold)
            Button({
                var url = c.publicUrl.trim().trimEnd('/')
                if (url.isNotEmpty() && !url.startsWith("http")) url = "https://$url"
                val next = c.copy(name = c.name.trim(), account = c.account.trim(), bucket = c.bucket.trim(),
                    accessKey = c.accessKey.trim(), secretKey = c.secretKey.trim(), publicUrl = url)
                if (next.name.isEmpty() || !next.ready) m.toast("Fill in every box") else m.connect(next, close)
            }, enabled = !m.busy) { Text("Connect") }
        }
        HorizontalDivider(color = Line)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Field("Your name", c.name) { c = c.copy(name = it) }
            Field("Cloudflare Account ID", c.account) { c = c.copy(account = it) }
            Field("Bucket name", c.bucket) { c = c.copy(bucket = it) }
            Field("Access Key ID", c.accessKey) { c = c.copy(accessKey = it) }
            Field("Secret Access Key", c.secretKey, secret = true) { c = c.copy(secretKey = it) }
            Field("Public bucket URL", c.publicUrl) { c = c.copy(publicUrl = it) }
            if (m.message.isNotEmpty()) Text(m.message, color = Red)
            Spacer(Modifier.height(160.dp))
        }
    }
}


private fun clock(sec: Double): String { val t = sec.toInt().coerceAtLeast(0); return "%d:%02d".format(t / 60, t % 60) }

/** Cut a part of a song, listen to it, then make it the ringtone, notification or alarm sound. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RingtoneMaker(m: Model, s: Song, close: () -> Unit) {
    val total = s.duration.coerceAtLeast(6.0)
    var start by remember(s.id) { mutableStateOf(0f) }
    var length by remember(s.id) { mutableStateOf(minOf(30.0, total).toFloat()) }
    var kind by remember(s.id) { mutableStateOf(1) }
    var working by remember { mutableStateOf(false) }
    var previewing by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf("") }
    val ui = rememberCoroutineScope()
    val player = remember { Player { previewing = false } }
    DisposableEffect(Unit) { onDispose { player.stop() } }
    val maxLength = minOf(40.0, total).toFloat()
    val len = length.coerceIn(minOf(5f, maxLength), maxLength)
    val room = (total.toFloat() - len).coerceAtLeast(0f)
    val from = start.coerceIn(0f, room)

    // The cut is made from the saved copy of the song, which is fetched first if it was never played here.
    suspend fun source(): java.io.File? = withContext(Dispatchers.IO) {
        Cache.file(s.file).takeIf { it.isFile } ?: runCatching { Cache.get(m.cfg.publicUrl, s.file) }.getOrNull()
    }
    suspend fun piece(): java.io.File? {
        val src = source() ?: run { note = "Could not get this song. Check your connection."; return null }
        val out = java.io.File(Platform.dataDir, "ringtone-cut." + Platform.cutExtension(src))
        val problem = withContext(Dispatchers.IO) { Platform.cutAudio(src, from.toDouble(), (from + len).toDouble(), out) }
        if (problem != null) { note = problem; return null }
        return out
    }

    Column(Modifier.fillMaxSize().background(Bg).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(close) { Text("Cancel") }
            Text("Make ringtone", Modifier.weight(1f), fontWeight = FontWeight.Bold)
        }
        HorizontalDivider(color = Line)
        Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(m, s.cover, Modifier.size(72.dp)); Spacer(Modifier.width(12.dp))
                Column { Text(s.title, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis); Text(s.credit, color = Mute, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            Text("Starts at ${clock(from.toDouble())}", fontWeight = FontWeight.SemiBold)
            Slider(from, { start = it; player.stop(); previewing = false }, valueRange = 0f..maxOf(room, 0.1f), enabled = room > 0f)
            Text("Length ${len.toInt()} seconds (ends at ${clock((from + len).toDouble())})", fontWeight = FontWeight.SemiBold)
            Slider(len, { length = it; player.stop(); previewing = false }, valueRange = minOf(5f, maxLength)..maxOf(maxLength, 5.1f), enabled = maxLength > 5f)
            Text("Use it as", fontWeight = FontWeight.SemiBold)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(kind == 1, { kind = 1 }, label = { Text("Ringtone") })
                FilterChip(kind == 2, { kind = 2 }, label = { Text("Notification") })
                FilterChip(kind == 4, { kind = 4 }, label = { Text("Alarm") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton({
                    if (previewing) { player.stop(); previewing = false }
                    else ui.launch {
                        if (m.isPlaying) m.toggle()
                        working = true; note = ""
                        val f = piece()
                        working = false
                        if (f != null) { previewing = true; player.play(f.toURI().toString(), 1f) { previewing = false; note = "Could not play the preview" } }
                    }
                }, enabled = !working) { Text(if (previewing) "Stop" else "Preview") }
                Button({
                    ui.launch {
                        player.stop(); previewing = false; working = true; note = ""
                        val f = piece()
                        if (f != null) note = withContext(Dispatchers.IO) { Platform.saveRingtone(f, s.title, kind) }
                        working = false
                    }
                }, enabled = !working) { Text(if (working) "Working…" else "Set") }
            }
            if (note.isNotEmpty()) Text(note, color = Purple)
            Text("Pick the part you like, listen to it, then press Set. The song is not changed.", color = Mute, fontSize = 12.sp)
        }
    }
}
