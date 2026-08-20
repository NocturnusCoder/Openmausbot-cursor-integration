package com.openmausbot.companion.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Ink = Color(0xFF0E0E12)
val Panel = Color(0xFF1A1A22)
val PanelRaised = Color(0xFF24242E)
val Orange = Color(0xFFE78531)
val OnInk = Color(0xFFF4F4F5)
val Muted = Color(0xFF9A9AA8)

private val scheme = darkColorScheme(
    primary = Orange,
    onPrimary = Color.White,
    background = Ink,
    onBackground = OnInk,
    surface = Panel,
    onSurface = OnInk,
    surfaceVariant = PanelRaised,
    onSurfaceVariant = Muted,
    secondary = Color(0xFF377FE6),
    error = Color(0xFFD94B52),
)

@Composable
fun OpenMausTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, content = content)
}

object MausPalette {
    private val hex = mapOf(
        "green" to Color(0xFF009957),
        "blue" to Color(0xFF377FE6),
        "red" to Color(0xFFD94B52),
        "orange" to Color(0xFFE78531),
        "purple" to Color(0xFF8057C8),
        "cyan" to Color(0xFF0EA5C6),
        "pink" to Color(0xFFD84F8B),
        "yellow" to Color(0xFFD8A729),
        "teal" to Color(0xFF01A492),
        "coral" to Color(0xFFE5634E),
    )

    fun color(name: String): Color = hex[name] ?: Color(0xFF8E8E93)
}
