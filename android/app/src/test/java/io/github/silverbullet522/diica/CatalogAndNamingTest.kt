package io.github.silverbullet522.diica

import io.github.silverbullet522.diica.data.Artist
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.data.PEYTON_ID
import io.github.silverbullet522.diica.data.Sources
import io.github.silverbullet522.diica.data.filterArtists
import io.github.silverbullet522.diica.data.formatPublicDate
import io.github.silverbullet522.diica.data.itemMatches
import io.github.silverbullet522.diica.data.orderArtists
import io.github.silverbullet522.diica.data.orderRarities
import io.github.silverbullet522.diica.data.sortPacks
import io.github.silverbullet522.diica.download.CardParts
import io.github.silverbullet522.diica.download.backBases
import io.github.silverbullet522.diica.download.cardFileNames
import io.github.silverbullet522.diica.download.cardParts
import io.github.silverbullet522.diica.download.collectionPath
import io.github.silverbullet522.diica.download.safeName
import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CatalogAndNamingTest {
    private fun localMs(year: Int, month: Int, day: Int) =
        LocalDateTime.of(year, month, day, 12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    @Test
    fun artistPriorityAndPackDates() {
        val artists = orderArtists(listOf(
            Artist(Sources.DiiCa, "z", "Zeta"),
            Artist(Sources.Liella, Sources.Liella.artistId!!, "Liella! Collection"),
            Artist(Sources.DiiCa, PEYTON_ID, "ペイトン尚未", "https://example.org/avatar"),
            Artist(Sources.Liyuu, Sources.Liyuu.artistId!!, "Liyuu"),
            Artist(Sources.DiiCa, "a", "alpha"),
            Artist(Sources.DiiCa, "z", "Zeta"),
        ))
        assertEquals(listOf("ペイトン尚未", "LIELLA", "LIYUU", "alpha", "Zeta"), artists.map { it.name })
        assertEquals("DiiCa:$PEYTON_ID", artists[0].key)
        assertEquals("https://example.org/avatar", artists[0].avatarUri)

        fun pack(id: String, date: Long?) = Collection(Sources.DiiCa, id, id, "a", "alpha", 1, date)
        assertEquals(listOf("new", "old", "undated"),
            sortPacks(listOf(pack("undated", null), pack("old", 1000), pack("new", 3000))).map { it.id })
    }

    @Test
    fun artistSearchPreservesDisplayNamesAndCatalogOrder() {
        val artists = orderArtists(listOf(
            Artist(Sources.DiiCa, "b", "Ｌｉｖｅ"),
            Artist(Sources.Liyuu, Sources.Liyuu.artistId!!, "Liyuu"),
            Artist(Sources.Liella, Sources.Liella.artistId!!, "Liella! Collection"),
        ))
        assertEquals(listOf("LIELLA", "LIYUU", "Ｌｉｖｅ"), filterArtists(artists, "　ｌI ").map { it.name })
        assertEquals(listOf("Ｌｉｖｅ"), filterArtists(artists, "ive").map { it.name })
        assertEquals(artists, filterArtists(artists, "　 "))
        assertTrue(filterArtists(artists, "missing").isEmpty())
    }

    @Test
    fun artistSearchHandlesHalfWidthKanaAndUpdatesAsArtistsArrive() {
        val artists = orderArtists(listOf(
            Artist(Sources.DiiCa, PEYTON_ID, "ペイトン尚未"),
            Artist(Sources.DiiCa, "a", "他の 人"),
        ))
        assertTrue(filterArtists(emptyList(), "ﾍﾟｲﾄﾝ").isEmpty())
        assertEquals(PEYTON_ID, filterArtists(artists, "ﾍﾟｲﾄﾝ").single().id)
        assertEquals(PEYTON_ID, filterArtists(artists, "尚未").single().id)
        assertEquals("a", filterArtists(artists, "他　の人").single().id)
    }

    @Test
    fun raritiesAreOrderedRarestFirstAndFiltersMatch() {
        assertEquals(listOf("リミテッド", "レア", "ノーマル", "Special"),
            orderRarities(listOf("ノーマル", "レア", null, "リミテッド", "Special", "レア")))
        val video = Item("v", "SR001", null, kind = "video", rarity = "スーパーレア")
        assertTrue(itemMatches(video, null, null))
        assertTrue(itemMatches(video, "video", "スーパーレア"))
        assertFalse(itemMatches(video, "audio", null))
        assertFalse(itemMatches(video, null, "リミテッド"))
        assertEquals("—", formatPublicDate(null))
    }

    @Test
    fun windowsNamesAreSafe() {
        assertEquals("_CON", safeName("CON"))
        assertEquals("Live_ 2026 _ Pack_", safeName("Live: 2026 / Pack?."))
        assertEquals("未命名", safeName("  ..  "))
        // Unicode spaces collapse like Python's \s (ideographic and no-break spaces).
        assertEquals("夏 Pack", safeName("夏\u3000\u00a0Pack"))
    }

    @Test
    fun fullWidthDigitsCountAsCardNumbers() {
        assertEquals(CardParts("Liyuu", "SR", "００１"), cardParts("Liyuu SR００１"))
    }

    @Test
    fun packFolderIsPublicDateAndTitle() {
        val pack = Collection(Sources.DiiCa, "pack-id", "ペイトン尚未バースデーパーティー2024「ミラクル」Pack", "a",
            "ペイトン尚未", 1, localMs(2025, 1, 1))
        assertEquals(listOf("ペイトン尚未", "[250101]ペイトン尚未バースデーパーティー2024「ミラクル」Pack"), collectionPath(pack))
        assertEquals(listOf("Artist", "Pack"), collectionPath(Collection(Sources.DiiCa, "id", "Pack", "a", "Artist", 1)))
    }

    @Test
    fun repeatedCardTitlesAreNumberedInPackOrder() {
        val cards = listOf(Item("a", "SR001", null), Item("b", "N001", null), Item("c", "SR001", null),
            Item("d", "sr001", null))
        assertEquals(mapOf("a" to "SR001", "b" to "N001", "c" to "SR001 (2)", "d" to "sr001 (3)"), cardFileNames(cards))
    }

    @Test
    fun cardTitlesSplitIntoPersonCodeAndNumber() {
        assertEquals(CardParts("伊達さゆり", "UR", "001"),
            cardParts("伊達さゆり UR001【Liella!ユニットライブ＆ファンミーティングツアー心・技・体！極上大冒険!! Pack】"))
        assertEquals(CardParts("Liyuu", "SR", "002"), cardParts("【Liella! Pack】Liyuu SR002"))
        assertEquals(CardParts("", "Limited", "001"), cardParts("Limited001"))
        assertNull(cardParts("【4_17(金)限定】『日本武道館』限定カード"))
        assertNull(cardParts("Liyuu 5th Anniversary"))
    }

    private fun card(id: String, title: String, rarity: String = "スーパーレア") = Item(id, title, null, rarity = rarity)

    @Test
    fun backNamesFollowPersonAndRarityCode() {
        assertEquals(mapOf("gold" to "back-伊達さゆり SR", "photo" to "back-ペイトン尚未 UR"), backBases(linkedMapOf(
            "gold" to listOf(card("a", "伊達さゆり SR001【Pack】"), card("b", "伊達さゆり SR002【Pack】")),
            "photo" to listOf(card("c", "【Pack】ペイトン尚未 UR001", "ウルトラレア")))))
        assertEquals(mapOf("u" to "back-UR", "n" to "back-N", "r" to "back-Liyuu R"), backBases(linkedMapOf(
            "u" to listOf(card("a", "UR001")),
            "n" to listOf(card("b", "結那 N001【P】"), card("c", "伊達さゆり N002【P】")),
            "r" to listOf(card("d", "Liyuu R001"), card("e", "Liyuu R002")))))
    }

    @Test
    fun clashingBackLabelsKeepTheCardNumber() {
        assertEquals(mapOf("one" to "back-伊達さゆり UR001", "two" to "back-伊達さゆり UR002", "gold" to "back-SR",
            "silver" to "back-SR"), backBases(linkedMapOf(
            "one" to listOf(card("a", "伊達さゆり UR001")),
            "two" to listOf(card("b", "伊達さゆり UR002")),
            "gold" to listOf(card("c", "SR001"), card("d", "SR002")),
            "silver" to listOf(card("e", "SR003"), card("f", "SR004")))))
    }

    @Test
    fun titlesWithoutCodeUseTheCardTitle() {
        assertEquals("back-【4_17(金)限定】『日本武道館』限定カード",
            backBases(mapOf("a" to listOf(card("a", "【4_17(金)限定】『日本武道館』限定カード"))))["a"])
    }
}
