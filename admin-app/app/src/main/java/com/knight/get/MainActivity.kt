package com.knight.get

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity

private enum class Tab(val label: String, val glyph: String) {
    Songs("Songs", "♪"), Find("Find", "🔍"), Web("Web", "🌐"), Transfers("Transfers", "⬇"), Settings("Settings", "⚙")
}

class MainActivity : ComponentActivity() {
    private val find: Downloader by viewModels()
    private val songs: SongsVm by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        // Edge to edge, so the screen can move above the keyboard instead of being covered by it.
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT))
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) shared(intent)
        Player.connect(this)
        setContent { KnightTheme { Root(find, songs) } }
    }

    override fun onStart() {
        super.onStart()
        // Carry on with anything left from before: downloads, uploads and songs waiting for the library.
        TransferService.start(this)
        songs.refresh()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        shared(intent)
    }

    private fun shared(intent: Intent) {
        intent.getStringExtra(Intent.EXTRA_TEXT)?.let { find.query = it }
    }
}

@Composable
private fun Root(find: Downloader, songs: SongsVm) {
    var tab by rememberSaveable { mutableStateOf(Tab.Songs) }
    val holder = rememberSaveableStateHolder()
    // A link shared into the app opens the Find tab.
    LaunchedEffect(find.query) { if (find.query.startsWith("http")) tab = Tab.Find }
    NotificationPermission()
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val active = Queue.jobs.count { !it.done && !it.failed && it.kind == GRAB } + Library.pending

    // The whole screen sits above the keyboard, and the bars are hidden while typing to leave more room.
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)
            .windowInsetsPadding(WindowInsets.safeDrawing)) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            holder.SaveableStateProvider(tab.name) {
                when (tab) {
                    Tab.Songs -> SongsScreen(songs, openSettings = { tab = Tab.Settings })
                    Tab.Find -> FindScreen(find)
                    Tab.Web -> WebScreen(onQueue = { url, title, height -> find.queue(url, title, height) }, onExit = { tab = Tab.Songs })
                    Tab.Transfers -> TransfersScreen(songs)
                    Tab.Settings -> SettingsScreen(songs, find)
                }
            }
        }
        if (!keyboardOpen) {
            MiniPlayer()
            NavigationBar(windowInsets = WindowInsets(0, 0, 0, 0)) {
                Tab.entries.forEach { t ->
                    NavigationBarItem(
                        selected = tab == t, onClick = { tab = t },
                        icon = {
                            if (t == Tab.Transfers && active > 0)
                                BadgedBox(badge = { Badge { Text("$active") } }) { Text(t.glyph) }
                            else Text(t.glyph)
                        },
                        label = { Text(t.label) })
                }
            }
        }
    }
}

@Composable
private fun NotificationPermission() {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}
