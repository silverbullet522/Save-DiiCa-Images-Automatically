package io.github.silverbullet522.diica.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit

internal enum class GalleryTheme(val id: String, val label: String) {
    SYSTEM("system", "跟随系统"), DAY("day", "日间"), NIGHT("night", "夜间");

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        DAY -> false
        NIGHT -> true
    }

    companion object {
        fun fromId(id: String?) = entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

/** Keep these local UI choices separate from the storage permission and download queue. */
internal class GalleryPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("gallery", Context.MODE_PRIVATE)

    var theme by mutableStateOf(GalleryTheme.fromId(prefs.getString("theme", null)))
        private set
    var compact by mutableStateOf(prefs.getBoolean("compact", false))
        private set
    var soundOn by mutableStateOf(prefs.getBoolean("draw_sound", true))
        private set
    var favoriteKeys by mutableStateOf(prefs.getStringSet("favorite_artists", null).orEmpty().toSet())
        private set

    fun chooseTheme(mode: GalleryTheme) {
        theme = mode
        prefs.edit { putString("theme", theme.id) }
    }

    fun toggleLayout() {
        compact = !compact
        prefs.edit { putBoolean("compact", compact) }
    }

    fun toggleSound() {
        soundOn = !soundOn
        prefs.edit { putBoolean("draw_sound", soundOn) }
    }

    fun toggleFavorite(key: String) {
        // Always replace the set so Compose sees the change and SharedPreferences owns its own copy.
        favoriteKeys = if (key in favoriteKeys) favoriteKeys - key else favoriteKeys + key
        prefs.edit { putStringSet("favorite_artists", favoriteKeys) }
    }
}
