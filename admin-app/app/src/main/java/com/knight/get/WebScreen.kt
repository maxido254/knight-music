package com.knight.get

import android.annotation.SuppressLint
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

private val sites = listOf(
    "YouTube" to "https://m.youtube.com",
    "TikTok" to "https://www.tiktok.com",
    "Facebook" to "https://m.facebook.com",
    "Instagram" to "https://www.instagram.com",
    "SoundCloud" to "https://m.soundcloud.com")

/** Remembers the page across tabs, because the browser itself is only created while this tab is open. */
private object Last { var url: String? = null }

private class Found(val url: String, val title: String)

/** The built-in browser. It is created only when this tab is opened, so it costs nothing the rest of the time. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebScreen(onQueue: (String, String, Int) -> Unit, onExit: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    var found by remember { mutableStateOf<Found?>(null) }

    BackHandler {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else onExit()
    }

    Column(Modifier.fillMaxSize()) {
        Row(Modifier.horizontalScroll(rememberScrollState())) {
            sites.forEach { (name, url) -> TextButton({ web?.loadUrl(url) }) { Text(name) } }
        }
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        // Stay inside the app: ignore links that try to open other apps.
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                            request.url.scheme !in listOf("http", "https")

                        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
                            if (url != null) Last.url = url
                        }
                    }
                    loadUrl(Last.url ?: sites[0].second)
                    web = this
                }
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            onRelease = { it.stopLoading(); it.destroy(); web = null })
        Button(
            {
                val w = web ?: return@Button
                val url = w.url ?: return@Button
                found = Found(url, w.title?.takeIf { it.isNotBlank() } ?: url)
            },
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) { Text("Download this video") }
    }

    found?.let { item ->
        AlertDialog(
            onDismissRequest = { found = null },
            title = { Text(item.title, maxLines = 2) },
            text = {
                Column {
                    listOf(
                        (if (Library.cfg != null) "Add to Knight Music (audio)" else "Audio (m4a)") to 0,
                        "Video 360p" to 360, "Video 720p" to 720, "Video 1080p" to 1080,
                    ).forEach { (label, height) ->
                        TextButton({ onQueue(item.url, item.title, height); found = null }, Modifier.fillMaxWidth()) { Text(label) }
                    }
                }
            },
            confirmButton = { TextButton({ found = null }) { Text("Cancel") } })
    }
}
