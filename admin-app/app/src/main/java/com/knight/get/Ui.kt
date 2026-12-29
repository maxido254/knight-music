package com.knight.get

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

val Gold = Color(0xFFF0BE3E)

@Composable
fun KnightTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = Gold, onPrimary = Color(0xFF1A1400),
            primaryContainer = Color(0xFF3A2E00), onPrimaryContainer = Color(0xFFFFE08A),
            secondaryContainer = Color(0xFF332A0B), onSecondaryContainer = Gold,
            background = Color(0xFF0B0B0B), onBackground = Color(0xFFEDE8DA),
            surface = Color(0xFF121212), onSurface = Color(0xFFEDE8DA),
            surfaceVariant = Color(0xFF242424), onSurfaceVariant = Color(0xFFB8B2A3),
            surfaceContainer = Color(0xFF1A1A1A), surfaceContainerHigh = Color(0xFF222222),
            outline = Color(0xFF5A5648)),
        content = content)
}

fun fmtDur(sec: Double): String {
    val s = sec.toInt()
    return "%d:%02d".format(s / 60, s % 60)
}

fun fmtSize(b: Long): String = when {
    b >= 1_073_741_824L -> "%.2f GB".format(b / 1_073_741_824.0)
    b >= 1_048_576L -> "%.1f MB".format(b / 1_048_576.0)
    else -> "${maxOf(1L, b / 1024)} KB"
}

@Composable
fun SwitchRow(title: String, text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked, onChange)
    }
}
