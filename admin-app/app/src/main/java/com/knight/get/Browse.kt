package com.knight.get

import android.annotation.SuppressLint
import android.webkit.*
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private val sites = listOf(
    "YouTube" to "https://m.youtube.com",
    "TikTok" to "https://www.tiktok.com",
    "Facebook" to "https://m.facebook.com",
    "Instagram" to "https://www.instagram.com",
    "SoundCloud" to "https://m.soundcloud.com")

@Composable
fun Home(vm: Downloader) {
    var tab by remember { mutableIntStateOf(0) }
    val context = LocalContext.current
    val web = remember { browser(context) }
    var found by remember { mutableStateOf<Item?>(null) }
    // A link shared into the app opens the search tab
    LaunchedEffect(vm.query) { if (vm.query.startsWith("http")) tab = 1 }

    Column(Modifier.fillMaxSize().safeDrawingPadding()) {
        TabRow(tab) {
            Tab(tab == 0, { tab = 0 }, text = { Text("Browse") })
            Tab(tab == 1, { tab = 1 }, text = { Text("Search") })
            Tab(tab == 2, { tab = 2 }, text = { Text("Library") })
        }
        Box(Modifier.weight(1f)) {
            if (tab == 2) Admin() else if (tab == 1) Screen(vm) else Column {
                BackHandler { if (web.canGoBack()) web.goBack() }
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    sites.forEach { (name, url) -> TextButton({ web.loadUrl(url) }) { Text(name) } }
                }
                Box(Modifier.weight(1f)) { AndroidView({ web.apply { (parent as? android.view.ViewGroup)?.removeView(this) } }, Modifier.fillMaxSize()) }
                Button({
                    val url = web.url ?: return@Button
                    found = Item(url, web.title ?: url, "", 0)
                }, Modifier.fillMaxWidth().padding(horizontal = 16.dp)) { Text("Download this video") }
            }
        }
        if (vm.queueStatus.isNotEmpty()) Row(Modifier.padding(horizontal = 16.dp)) {
            Text(vm.queueStatus, Modifier.weight(1f).padding(vertical = 8.dp), maxLines = 2)
            if (vm.downloading) TextButton(vm::stop) { Text("Stop") }
        }
    }

    found?.let { item ->
        AlertDialog(
            onDismissRequest = { found = null },
            title = { Text(item.title, maxLines = 2) },
            text = {
                Column {
                    listOf((if (Library.cfg != null) "Upload to Knight Music" else "Audio (m4a)") to 0, "Video 360p" to 360, "Video 720p" to 720, "Video 1080p" to 1080)
                        .forEach { (label, height) ->
                            TextButton({ vm.grab(item, height); found = null }, Modifier.fillMaxWidth()) { Text(label) }
                        }
                }
            },
            confirmButton = { TextButton({ found = null }) { Text("Cancel") } })
    }
}

@SuppressLint("SetJavaScriptEnabled")
private fun browser(context: android.content.Context) = WebView(context).apply {
    settings.javaScriptEnabled = true
    settings.domStorageEnabled = true
    webViewClient = object : WebViewClient() {
        // A heavy video page can kill its process; without this Android closes the whole app
        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            (view.parent as? android.view.ViewGroup)?.removeView(view)
            view.destroy()
            (context as? android.app.Activity)?.recreate()
            return true
        }
        // Stay inside the app: ignore links that try to open other apps
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
            request.url.scheme !in listOf("http", "https")
    }
    loadUrl(sites[0].second)
}
