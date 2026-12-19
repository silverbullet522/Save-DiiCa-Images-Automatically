package io.github.silverbullet522.diica

import io.github.silverbullet522.diica.data.Artist
import io.github.silverbullet522.diica.data.Sources
import io.github.silverbullet522.diica.data.artistResults
import io.github.silverbullet522.diica.data.orderArtists
import io.github.silverbullet522.diica.ui.GalleryTheme
import io.github.silverbullet522.diica.ui.rarityStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GalleryPreferencesTest {
    private val artists = orderArtists(listOf(
        Artist(Sources.DiiCa, "duplicate", "Li Bright"),
        Artist(Sources.Liella, "duplicate", "Liella! Collection"),
        Artist(Sources.DiiCa, "x", "Ａｌｐｈａ"),
    ))

    @Test
    fun rarityBadgesMatchAliasesWithoutGuessingUnlistedNames() {
        assertEquals("UR", rarityStyle("ウルトラレア")?.code)
        assertEquals("SR", rarityStyle(" Super Rare ")?.code)
        assertEquals("R", rarityStyle("r")?.code)
        assertEquals("N", rarityStyle("ノーマル")?.code)
        assertEquals("Limited", rarityStyle("リミテッド")?.code)
        assertNull(rarityStyle(null))
        assertNull(rarityStyle("Rare 2"))
    }

    @Test
    fun preferencesDefaultToSystemAndResolveBothOverrides() {
        assertEquals(GalleryTheme.SYSTEM, GalleryTheme.fromId(null))
        assertEquals(GalleryTheme.SYSTEM, GalleryTheme.fromId("unknown"))
        for (mode in GalleryTheme.entries) assertEquals(mode, GalleryTheme.fromId(mode.id))
        for (systemDark in listOf(true, false)) {
            assertEquals(systemDark, GalleryTheme.SYSTEM.isDark(systemDark))
            assertFalse(GalleryTheme.DAY.isDark(systemDark))
            assertTrue(GalleryTheme.NIGHT.isDark(systemDark))
        }
    }

    @Test
    fun favoritesUseSourceAndIdAndFollowTheSearch() {
        val favorites = setOf("Liella:duplicate", "DiiCa:x")
        val result = artistResults(artists, "ｌ ｉ", favorites)
        assertEquals(listOf("LIELLA", "Li Bright"), result.all.map { it.name })
        assertEquals("LIELLA", result.favorites.single().name)
        assertTrue(artistResults(artists, "bright", favorites).favorites.isEmpty())
        assertEquals(artists, artistResults(artists, "", favorites).all)
    }

    @Test
    fun countsOnlyIncludeAvailableFavoritesInCatalogOrder() {
        val favorites = setOf("DiiCa:x", "missing", "Liella:duplicate")
        assertTrue(artistResults(emptyList(), "", favorites).favorites.isEmpty())
        assertEquals(listOf("LIELLA", "Ａｌｐｈａ"), artistResults(artists, "", favorites).favorites.map { it.name })
        assertTrue(artistResults(artists, "", emptySet()).favorites.isEmpty())
    }
}
