package com.knight.get

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp

@Composable
fun SettingsScreen(songs: SongsVm, find: Downloader) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current

    var name by rememberSaveable { mutableStateOf("") }
    var account by rememberSaveable { mutableStateOf("") }
    var bucket by rememberSaveable { mutableStateOf("") }
    var access by rememberSaveable { mutableStateOf("") }
    var secret by rememberSaveable { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var leave by remember { mutableStateOf(false) }
    var clear by remember { mutableStateOf(false) }

    val connect = {
        focus.clearFocus()
        error = ""
        songs.connect(Cfg(name.trim(), account.trim(), bucket.trim(), access.trim(), secret.trim())) { e ->
            if (e != null) error = e else secret = ""
        }
    }
    val ready = name.isNotBlank() && account.isNotBlank() && bucket.isNotBlank() && access.isNotBlank() && secret.isNotBlank()

    // The form scrolls, and the screen sits above the keyboard, so the field in use is always in view.
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {

        Text("Knight Music", style = MaterialTheme.typography.titleLarge)
        if (!songs.connected) {
            Text("Connect once. The details are kept encrypted on this phone.", style = MaterialTheme.typography.bodySmall)
            val next = KeyboardOptions(imeAction = ImeAction.Next)
            OutlinedTextField(name, { name = it }, Modifier.fillMaxWidth(), label = { Text("Your name") },
                singleLine = true, keyboardOptions = next)
            OutlinedTextField(account, { account = it }, Modifier.fillMaxWidth(), label = { Text("Cloudflare account ID") },
                singleLine = true, keyboardOptions = next)
            OutlinedTextField(bucket, { bucket = it }, Modifier.fillMaxWidth(), label = { Text("Bucket name") },
                singleLine = true, keyboardOptions = next)
            OutlinedTextField(access, { access = it }, Modifier.fillMaxWidth(), label = { Text("Access key ID") },
                singleLine = true, keyboardOptions = next)
            OutlinedTextField(secret, { secret = it }, Modifier.fillMaxWidth(), label = { Text("Secret access key") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { if (ready) connect() }))
            if (error.isNotEmpty()) Text(error, color = MaterialTheme.colorScheme.error)
            Button({ connect() }, enabled = ready && !songs.busy) { Text(if (songs.busy) "Connecting…" else "Connect") }
        } else {
            Text("Connected to ${Library.cfg?.bucket.orEmpty()} as ${Library.cfg?.name.orEmpty()}")
            OutlinedButton({ leave = true }) { Text("Disconnect") }
        }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("On this phone", style = MaterialTheme.typography.titleLarge)
        SwitchRow("Keep every song on this phone",
            "Downloads the whole library so it plays with no internet.", Prefs.keepAll) {
            Prefs.set("keepAll", it)
            if (it) { Queue.offline(songs.rows.map { r -> r.song }); TransferService.start(context) } else Queue.stopOffline()
        }
        SwitchRow("Wi-Fi only for saving songs",
            "Does not use mobile data to save songs on the phone.", Prefs.wifiOnly) { Prefs.set("wifiOnly", it) }
        SwitchRow("Sort genres and find artist pictures",
            "Looks up songs with no genre, and artists with no picture, on music websites, like the web admin does.", Prefs.autoSort) {
            Prefs.set("autoSort", it)
            if (it) Auto.sortSoon(context)
        }
        val count = remember(Offline.version) { Offline.count() }
        val size = remember(Offline.version) { Offline.bytes() }
        Text("$count songs saved, ${fmtSize(size)}", style = MaterialTheme.typography.bodyMedium)
        if (count > 0) OutlinedButton({ clear = true }) { Text("Free up space") }

        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Text("Downloading", style = MaterialTheme.typography.titleLarge)
        Text(
            "yt-dlp updates itself about once a day. If downloads fail with an error, update it now.",
            style = MaterialTheme.typography.bodySmall)
        OutlinedButton({ find.update() }, enabled = !find.busy) { Text("Update yt-dlp now") }
        if (find.status.startsWith("Updating") || find.status.startsWith("yt-dlp")) Text(find.status)

        val power = context.getSystemService(PowerManager::class.java)
        val unrestricted = power?.isIgnoringBatteryOptimizations(context.packageName) == true
        Text(
            if (unrestricted) "Battery: downloads can continue in the background."
            else "Battery: the phone may stop downloads when the screen is off. Allow the app to run in the background.",
            style = MaterialTheme.typography.bodySmall)
        if (!unrestricted) OutlinedButton({
            runCatching {
                context.startActivity(
                    Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
            }
        }) { Text("Allow background downloads") }
        Spacer(Modifier.height(120.dp))
    }

    if (leave) AlertDialog(
        onDismissRequest = { leave = false },
        title = { Text("Disconnect?") },
        text = { Text("The saved details and the list stored on this phone are removed. Your songs in Knight Music are not touched.") },
        confirmButton = { TextButton({ leave = false; songs.disconnect() }) { Text("Disconnect") } },
        dismissButton = { TextButton({ leave = false }) { Text("Cancel") } })

    if (clear) AlertDialog(
        onDismissRequest = { clear = false },
        title = { Text("Remove saved songs from this phone?") },
        text = { Text("They stay in Knight Music and can be saved again. Turn off \"Keep every song\" first, or they are saved again.") },
        confirmButton = { TextButton({ clear = false; Queue.stopOffline(); Offline.removeAll() }) { Text("Remove") } },
        dismissButton = { TextButton({ clear = false }) { Text("Cancel") } })
}
