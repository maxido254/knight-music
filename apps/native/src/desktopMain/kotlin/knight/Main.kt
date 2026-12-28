package knight

import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState

fun main() = application {
    Window(onCloseRequest = ::exitApplication, title = "K-night Admin", icon = painterResource("icon.png"),
        state = rememberWindowState(size = DpSize(1200.dp, 800.dp))) { App() }
}
