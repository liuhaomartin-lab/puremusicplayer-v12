package com.puremusic.player.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA78BFA),
    onPrimary = Color(0xFF1E1338),
    primaryContainer = Color(0xFF312457),
    onPrimaryContainer = Color(0xFFE9DDFF),
    secondary = Color(0xFFF59E0B),
    background = Color(0xFF0E0F14),
    surface = Color(0xFF161822),
    surfaceVariant = Color(0xFF212433),
    onBackground = Color(0xFFF3F4F8),
    onSurface = Color(0xFFF3F4F8),
    onSurfaceVariant = Color(0xFF9CA3AF)
)

@Composable
fun PureMusicTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = DarkColors,
        content = content
    )
}
