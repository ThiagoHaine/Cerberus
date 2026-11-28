package app.gamenative.ui.screen.cerberus

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

object CerberusTokens {
    val ink = Color(0xFF101114)
    val panel = Color(0xFF1B1D22)
    val paper = Color(0xFFF3F4F6)
    val muted = Color(0xFFA8ABB4)
    val accent = Color(0xFF8B5CF6)
    val spaceXs = 4.dp
    val spaceSm = 8.dp
    val spaceMd = 12.dp
    val spaceLg = 16.dp
    val spaceXl = 24.dp
    val touch = 48.dp
}

@Composable
fun Modifier.cerberusFocusRing(): Modifier {
    var focused by remember { mutableStateOf(false) }
    return this
        .onFocusChanged { focused = it.isFocused }
        .border(width = if (focused) 2.dp else 0.dp, color = CerberusTokens.accent)
        .focusable()
}
