package io.github.silverbullet522.diica.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** Palette of the desktop app (after liyuu.utoniq.com): teal actions, pink selection. */
object Palette {
    val Teal = Color(0xFF065F6C)
    val TealDark = Color(0xFF044C57)
    val TealTint = Color(0xFFE6F1F2)
    val Pink = Color(0xFFFFAFD3)
    val Cyan = Color(0xFF5CCEEA)
    val Ink = Color(0xFF20343F)
    val Muted = Color(0xFF677982)
    val Night = Color(0xFF0F1A1E)
    val NightText = Color(0xFFCDDADD)
    val NightButton = Color(0xFF1C2A2F)
    val AlertDot = Color(0xFFF83D53)
}

private val LightColors = lightColorScheme(
    primary = Palette.Teal,
    onPrimary = Color.White,
    primaryContainer = Palette.TealTint,
    onPrimaryContainer = Palette.TealDark,
    secondary = Palette.Teal,
    onSecondary = Color.White,
    secondaryContainer = Palette.TealTint,
    onSecondaryContainer = Palette.TealDark,
    tertiary = Palette.Pink,
    onTertiary = Palette.Ink,
    background = Color.White,
    onBackground = Palette.Ink,
    surface = Color.White,
    onSurface = Palette.Ink,
    surfaceVariant = Color(0xFFE9EEF0),
    onSurfaceVariant = Palette.Muted,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFF4F7F8),
    surfaceContainer = Color(0xFFF0F4F5),
    surfaceContainerHigh = Color(0xFFEAEFF1),
    surfaceContainerHighest = Color(0xFFE4EAEC),
    outline = Color(0xFFCAD6DA),
    outlineVariant = Color(0xFFE3E9EC),
    error = Color(0xFFD8344A),
    errorContainer = Color(0xFFFFF4F6),
    onErrorContainer = Palette.Ink,
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFF7CCFD9),
    onPrimary = Color(0xFF00363D),
    primaryContainer = Color(0xFF1C3A40),
    onPrimaryContainer = Color(0xFFBFEFF5),
    secondary = Color(0xFF7CCFD9),
    onSecondary = Color(0xFF00363D),
    secondaryContainer = Color(0xFF1F3A3F),
    onSecondaryContainer = Color(0xFFBFEFF5),
    tertiary = Palette.Pink,
    onTertiary = Palette.Ink,
    background = Palette.Night,
    onBackground = Color(0xFFDDE6E9),
    surface = Palette.Night,
    onSurface = Color(0xFFDDE6E9),
    surfaceVariant = Color(0xFF24343A),
    onSurfaceVariant = Color(0xFF9AAEB5),
    surfaceContainerLowest = Color(0xFF0A1316),
    surfaceContainerLow = Color(0xFF16242A),
    surfaceContainer = Color(0xFF1A292F),
    surfaceContainerHigh = Color(0xFF213137),
    surfaceContainerHighest = Color(0xFF283A40),
    outline = Color(0xFF4A5E65),
    outlineVariant = Color(0xFF2C3D43),
    error = Color(0xFFFF8A9A),
    errorContainer = Color(0xFF3A1E25),
    onErrorContainer = Color(0xFFFFD9DF),
)

@Composable
fun DiiCaTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkColors else LightColors, content = content)
}
