package io.github.silverbullet522.diica.ui

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

/** Concert colors shared by the gallery, artwork and immersive viewer. */
object Palette {
    val Violet = Color(0xFF6842D9)
    val Lavender = Color(0xFFCDBBFF)
    val Pink = Color(0xFFFF92BD)
    val Mint = Color(0xFF95E4CE)
    val Ink = Color(0xFF29213F)
    val Night = Color(0xFF100F21)
    val NightText = Color(0xFFD8D1ED)
    val NightButton = Color(0xFF332C4B)
}

private val LightColors = lightColorScheme(
    primary = Palette.Violet,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFEFE9FF),
    onPrimaryContainer = Color(0xFF5530B5),
    secondary = Color(0xFF675687),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFEFE9FF),
    onSecondaryContainer = Color(0xFF513695),
    tertiary = Color(0xFFAC346B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFE3EF),
    onTertiaryContainer = Color(0xFF8D2454),
    background = Color(0xFFFAF8FD),
    onBackground = Palette.Ink,
    surface = Color.White,
    onSurface = Palette.Ink,
    surfaceVariant = Color(0xFFEFEAF7),
    onSurfaceVariant = Color(0xFF6F6683),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color.White,
    surfaceContainer = Color(0xFFF7F5FD),
    surfaceContainerHigh = Color(0xFFF2EFFA),
    surfaceContainerHighest = Color(0xFFECE7F7),
    outline = Color(0xFF9386AC),
    outlineVariant = Color(0xFFE8E3F2),
    error = Color(0xFFAE3055),
    errorContainer = Color(0xFFFFEBF0),
    onErrorContainer = Color(0xFF79223C),
)

private val DarkColors = darkColorScheme(
    primary = Palette.Lavender,
    onPrimary = Color(0xFF2C126D),
    primaryContainer = Color(0xFF413068),
    onPrimaryContainer = Color(0xFFE6DCFF),
    secondary = Color(0xFFCFC2EC),
    onSecondary = Palette.Ink,
    secondaryContainer = Color(0xFF3A3054),
    onSecondaryContainer = Color(0xFFEDE4FF),
    tertiary = Palette.Pink,
    onTertiary = Palette.Ink,
    tertiaryContainer = Color(0xFF522542),
    onTertiaryContainer = Color(0xFFFFD5E7),
    background = Palette.Night,
    onBackground = Color(0xFFF3EFFF),
    surface = Color(0xFF1D1B33),
    onSurface = Color(0xFFF3EFFF),
    surfaceVariant = Color(0xFF332B4A),
    onSurfaceVariant = Color(0xFFC3BBD6),
    surfaceContainerLowest = Color(0xFF100D1F),
    surfaceContainerLow = Color(0xFF1D1B33),
    surfaceContainer = Color(0xFF27213C),
    surfaceContainerHigh = Color(0xFF302846),
    surfaceContainerHighest = Color(0xFF3A3051),
    outline = Color(0xFFA393BF),
    outlineVariant = Color(0xFF373250),
    error = Color(0xFFFF9FBB),
    errorContainer = Color(0xFF512237),
    onErrorContainer = Color(0xFFFFD9E5),
)

internal val LocalGalleryDark = compositionLocalOf { false }
internal val LocalGalleryMotion = compositionLocalOf { true }
internal val LocalGalleryPreferences = compositionLocalOf<GalleryPreferences> { error("Missing DiiCaTheme") }

/** Compose scales its own animations. Skip decorative layers altogether when motion is disabled. */
@Composable
private fun motionEnabled(): Boolean {
    val resolver = LocalContext.current.contentResolver
    val key = Settings.Global.ANIMATOR_DURATION_SCALE
    var enabled by remember { mutableStateOf(ValueAnimator.areAnimatorsEnabled()) }
    DisposableEffect(resolver) {
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                enabled = Settings.Global.getFloat(resolver, key, 1f) > 0f
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(key), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return enabled
}

@Composable
fun DiiCaTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val settings = remember(context) { GalleryPreferences(context) }
    val dark = settings.theme.isDark(isSystemInDarkTheme())
    val view = LocalView.current
    DisposableEffect(view, dark) {
        val window = (view.context as? android.app.Activity)?.window
        if (window != null) {
            val bars = WindowCompat.getInsetsController(window, view)
            bars.isAppearanceLightStatusBars = !dark
            bars.isAppearanceLightNavigationBars = !dark
        }
        onDispose { }
    }
    CompositionLocalProvider(LocalGalleryDark provides dark, LocalGalleryPreferences provides settings,
        LocalGalleryMotion provides motionEnabled()) {
        MaterialTheme(colorScheme = if (dark) DarkColors else LightColors, content = content)
    }
}
