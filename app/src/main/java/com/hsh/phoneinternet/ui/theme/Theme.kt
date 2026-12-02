package com.hsh.phoneinternet.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFF6E9BFF),
    onPrimary = Color(0xFF06122B),
    primaryContainer = Color(0xFF1B2C52),
    onPrimaryContainer = Color(0xFFD8E3FF),
    secondary = Color(0xFF8FD3B6),
    onSecondary = Color(0xFF06122B),
    background = Color(0xFF070B14),
    onBackground = Color(0xFFE6ECF7),
    surface = Color(0xFF0E1524),
    onSurface = Color(0xFFE6ECF7),
    surfaceVariant = Color(0xFF18202F),
    onSurfaceVariant = Color(0xFFB4BFD2),
    outline = Color(0xFF2C3648),
    error = Color(0xFFFF8A8A),
    onError = Color(0xFF2A0808),
)

@Composable
fun DataOneTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DarkColors, content = content)
}
