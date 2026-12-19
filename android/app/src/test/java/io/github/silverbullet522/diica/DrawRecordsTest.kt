package io.github.silverbullet522.diica

import io.github.silverbullet522.diica.data.ArtistRecord
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.data.Sources
import io.github.silverbullet522.diica.ui.AlbumFilter
import io.github.silverbullet522.diica.ui.DrawCodec
import io.github.silverbullet522.diica.ui.DrawKey
import io.github.silverbullet522.diica.ui.DrawSession
import io.github.silverbullet522.diica.ui.recordDraw
import io.github.silverbullet522.diica.ui.revealedCount
import io.github.silverbullet522.diica.ui.soundName
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawRecordsTest {
    private val artist = ArtistRecord("DiiCa:artist", Sources.DiiCa, "artist", "歌手", "avatar")
    private val pack = Collection(Sources.DiiCa, "id", "光と星", "artist", "歌手", 2, 1700000000123L, "cover", "avatar")
    private val a = Item("⭐", "第一章「光」\n\"A\"", "front", "small", "medium", "wallpaper", "SSR", "back", "s", "m")
    private val b = Item("2", "第二章", null)
    private val ten = listOf(a, a, b, a, b, b, b, b, a, b)
    private val update = recordDraw(artist, pack, emptyMap(), ten)

    @Test fun copyNumberIsCapturedInOrderAtTheTimeOfEachPull() {
        assertEquals(setOf(0, 2), update.newPositions)
        val old = DrawCodec.batch(DrawCodec.batch(update.cards))
        assertEquals(ten.map { it.id }, old.map { it.item.id })
        assertEquals(ten.map { it.title }, old.map { it.item.title })
        assertEquals(ten.map { it.rarity }, old.map { it.item.rarity })
        assertEquals(listOf(1, 2, 1, 3, 2, 3, 4, 5, 4, 6), old.map { it.copy })
        assertNull(old.first().item.uri)
        assertEquals(ten, DrawCodec.catalog(DrawCodec.catalog(ten)))
    }

    @Test fun reopeningRestoresCountsAndKeepsNewMarkersAccurateAcrossBatches() {
        val raw = DrawCodec.summary(update.summary)
        assertFalse(raw.contains("applicationKey"))
        assertFalse(raw.contains(Sources.DiiCa.endpoint))
        val saved = DrawCodec.summary(DrawKey(pack), raw)
        assertEquals(update.summary, saved)
        val session = DrawSession(saved)
        assertTrue(session.results.isEmpty())
        val next = recordDraw(artist, pack, session.counts, listOf(a))
        session.commit(next)
        session.commit(next)
        assertEquals(mapOf(a.id to 5, b.id to 6), session.counts)
        assertEquals(11L, session.total)
        assertTrue(session.newPositions.isEmpty())
        assertEquals(4, saved.counts[a.id])
    }

    @Test fun recordsCannotMixSourcesOrPackIds() {
        val second = pack.copy(source = Sources.Liyuu)
        val keys = setOf(DrawKey(pack), DrawKey(second), DrawKey(pack.copy(id = "another")))
        assertEquals(3, keys.size)
        assertThrows(IllegalArgumentException::class.java) { recordDraw(artist, second, emptyMap(), ten) }
        assertThrows(IllegalArgumentException::class.java) { recordDraw(artist, pack, emptyMap(), ten.take(2)) }
    }

    @Test fun filtersUseMembershipOfTheActiveCatalogueAndKeepItsOrder() {
        val cards = listOf(a, b)
        val counts = mapOf("removed" to 3, b.id to 7)
        assertEquals(cards, AlbumFilter.All.apply(cards, counts))
        assertEquals(listOf(b), AlbumFilter.Collected.apply(cards, counts))
        assertEquals(listOf(a), AlbumFilter.Missing.apply(cards, counts))
        val edited = recordDraw(artist, pack, counts, listOf(a), cards).summary
        assertEquals(11L, edited.total)
        assertEquals(2, edited.found)
        assertEquals(edited, DrawCodec.summary(DrawKey(pack), DrawCodec.summary(edited)))
    }

    @Test fun malformedArchivesDoNotTurnIntoAnEmptyProgressRecord() {
        val key = DrawKey(pack)
        val invalid = DrawCodec.summary(update.summary.copy(counts = mapOf(b.id to 0)))
        assertThrows(IllegalArgumentException::class.java) { DrawCodec.summary(key, invalid) }
        assertThrows(IllegalArgumentException::class.java) { DrawCodec.summary(key, "{}") }
        assertThrows(IllegalArgumentException::class.java) { DrawCodec.batch("[]") }
        assertThrows(ArithmeticException::class.java) {
            recordDraw(artist, pack, mapOf(a.id to Int.MAX_VALUE), listOf(a))
        }
    }

    @Test fun soundsUseTheSameNormalizedRaritiesAsThePool() {
        assertEquals(listOf("limited", "ur", "sr", "r", "n", "n"),
            listOf("lr", "ＵＲ", "SSR", "レア", null, "unknown").map { soundName(a.copy(rarity = it)) })
    }

    @Test fun revealClockCrossesEachCueOnceAndCatchesUpToSkippedFrames() {
        for (cards in listOf(ten, listOf(a))) {
            val steps = (0..1000).map { revealedCount(cards, it / 1000f) }
            assertEquals((0..cards.size).toList(), steps.distinct())
            assertTrue(steps.zipWithNext().all { (a, b) -> b >= a })
            assertEquals(cards.size, revealedCount(cards, 1f))
        }
    }
}
