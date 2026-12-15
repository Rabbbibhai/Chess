package com.dawgit.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

val Purple = Color(0xFF8B5CF6)
val Pink = Color(0xFFF43F5E)
val Cyan = Color(0xFF22D3EE)
val Yellow = Color(0xFFFFB703)
val Green = Color(0xFF34D399)

private val DarkScheme = darkColorScheme(
    primary = Purple, onPrimary = Color.White, secondary = Cyan, onSecondary = Color(0xFF00222A),
    tertiary = Yellow, background = Color(0xFF14121F), onBackground = Color(0xFFF3F0FF),
    surface = Color(0xFF1F1B2E), onSurface = Color(0xFFF3F0FF), surfaceVariant = Color(0xFF2A2540),
    onSurfaceVariant = Color(0xFFB9B2D6), error = Pink
)

private val LightScheme = lightColorScheme(
    primary = Purple, onPrimary = Color.White, secondary = Color(0xFF0891B2), tertiary = Color(0xFFD97706),
    background = Color(0xFFF7F5FF), onBackground = Color(0xFF1B1630), surface = Color.White,
    onSurface = Color(0xFF1B1630), surfaceVariant = Color(0xFFEAE6FA), onSurfaceVariant = Color(0xFF5B5478), error = Pink
)

/** mode: 0 = dark (default), 1 = light, 2 = follow system */
@Composable
fun DawgTheme(mode: Int, content: @Composable () -> Unit) {
    val dark = when (mode) {
        1 -> false
        2 -> isSystemInDarkTheme()
        else -> true
    }
    MaterialTheme(colorScheme = if (dark) DarkScheme else LightScheme, typography = Typography(), content = content)
}
