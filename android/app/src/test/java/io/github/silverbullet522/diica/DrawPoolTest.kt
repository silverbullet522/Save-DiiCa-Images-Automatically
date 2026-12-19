package io.github.silverbullet522.diica

import io.github.silverbullet522.diica.data.ArtistRecord
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Detail
import io.github.silverbullet522.diica.data.DetailPage
import io.github.silverbullet522.diica.data.DownloadException
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.data.Sources
import io.github.silverbullet522.diica.ui.DetailState
import io.github.silverbullet522.diica.ui.DrawPool
import io.github.silverbullet522.diica.ui.DrawSession
import io.github.silverbullet522.diica.ui.RarityStyle
import io.github.silverbullet522.diica.ui.rarityStyle
import io.github.silverbullet522.diica.ui.recordDraw
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawPoolTest {
    private fun DrawSession.draw(pool: DrawPool, count: Int) {
        val artist = ArtistRecord("DiiCa:artist", Sources.DiiCa, "artist", "Artist", null)
        commit(recordDraw(artist, page(null).detail.collection, counts, pool.draw(count)))
    }

    private fun card(id: String, rarity: String? = id) = Item(id, "Limited UR $id", null, rarity = rarity)
    private fun page(next: String?, vararg cards: Item) = DetailPage(Detail(
        Collection(Sources.DiiCa, "pack", "Pack", "artist", "Artist", 99),
        "", null, cards.toList()), next)

    @Test fun namesAreNormalizedButNeverInferredFromTheTitle() {
        val aliases = mapOf(
            RarityStyle.Limited to listOf(" リミテッド ", "LIMITED", "lr", "Ｌ", "lim"),
            RarityStyle.Ultra to listOf("ウルトラレア", "Ultra Rare", "ｕＲ"),
            RarityStyle.Super to listOf("スーパーレア", "Super Rare", "ＳｓＲ", "sr"),
            RarityStyle.Rare to listOf("レア", "rare", "R"),
            RarityStyle.Normal to listOf("ノーマル", "NORMAL", "ｎ"))
        aliases.forEach { (tier, words) -> words.forEach { assertEquals(tier, rarityStyle(it)) } }
        val unknown = DrawPool(listOf(card("1", null), card("2", " "), card("3", "UR 001")))
        assertEquals(RarityStyle.Normal, unknown.tiers.single().rarity)
        assertEquals(3, unknown.tiers.single().cards.size)
    }

    @Test fun everyIntegerTicketHasExactlyOneTierIndependentOfNumberOfCards() {
        val pool = DrawPool(listOf("n", "ur", "ssr", "r", "lim", "lr", "l").map { card(it) })
        val hits = (0 until 100).map { ticket ->
            val draw = pool.draw(1) { bound -> if (bound == 100) ticket else 0 }
            rarityStyle(draw.single().rarity)!!
        }.groupingBy { it }.eachCount()
        assertEquals(listOf(1, 3, 12, 29, 55), RarityStyle.entries.map { hits[it] })
        assertEquals(listOf("1%", "3%", "12%", "29%", "55%"), pool.tiers.map(pool::percentage))
    }

    @Test fun missingTiersRenormalizeAndDuplicateIdsOnlyCountOnce() {
        val pool = DrawPool(listOf(card("a", "N"), card("b", "R"), card("a", "UR"), card("c", "R")))
        assertEquals(3, pool.size)
        assertEquals(listOf("9.38%", "90.63%"), pool.tiers.map(pool::percentage))
        val stream = ArrayDeque(listOf(3, 1))
        val bounds = mutableListOf<Int>()
        assertEquals("c", pool.draw(1) { bounds += it; stream.removeFirst() }.single().id)
        assertEquals(listOf(32, 2), bounds)
    }

    @Test fun tenPullsCanAllBeNormalAndRepeated() {
        val pool = DrawPool(listOf(card("n"), card("ur")))
        var picks = 0
        val results = pool.draw(10) { bound -> picks++; bound - 1 }
        assertEquals(List(10) { "n" }, results.map { it.id })
        assertEquals(20, picks)
    }

    @Test fun countersTrackUniqueIdsAcrossBatchesAndStayPerSession() {
        val pool = DrawPool(listOf(card("sr")))
        val session = DrawSession()
        session.draw(pool, 10)
        assertEquals(1, session.added)
        assertEquals(setOf(0), session.newPositions)
        assertEquals(10, session.results.size)
        session.draw(pool, 1)
        assertEquals(0, session.added)
        assertTrue(session.newPositions.isEmpty())
        assertEquals(1, session.results.size)
        assertEquals(11L, session.total)
        assertEquals(setOf("sr"), session.collected)
        assertEquals(0L, DrawSession().total)
    }

    @Test fun anEmptyPoolOrInvalidCountCannotAdvanceTheSession() {
        val session = DrawSession()
        assertThrows(IllegalArgumentException::class.java) { session.draw(DrawPool(emptyList()), 1) }
        assertThrows(IllegalArgumentException::class.java) { session.draw(DrawPool(listOf(card("sr"))), 2) }
        assertEquals(0L, session.total)
    }

    @Test fun preparationResumesFromGalleryCursorAndCompletesBeforeDrawing() = runBlocking {
        val state = DetailState()
        state.loadNext { _, _ -> page("b", card("n"), card("n")) }
        val visited = mutableListOf<String?>()
        val pool = state.prepareDraw { cursor, _ ->
            visited += cursor
            if (cursor == "b") page("c", card("sr")) else page(null, card("sr"), card("ur"))
        }!!
        assertEquals(listOf("b", "c"), visited)
        assertEquals(3, pool.size)
        assertEquals(3, state.items.size)
        assertEquals(3, state.prepareDraw { _, _ -> error("should use cache") }!!.size)
    }

    @Test fun failureNeverOffersAPartialPoolAndRetryUsesTheLastGoodCursor() = runBlocking {
        val state = DetailState()
        val partial = state.prepareDraw { cursor, seen ->
            if (cursor == null) page("next", card("r"))
            else {
                seen += "invalid"
                throw DownloadException("offline")
            }
        }
        assertNull(partial)
        assertEquals("offline", state.error)
        assertFalse(state.complete)
        val pool = state.prepareDraw { cursor, seen ->
            assertEquals("next", cursor)
            assertFalse("invalid" in seen)
            page(null, card("lr"))
        }
        assertEquals(2, pool!!.size)
        assertTrue(state.complete)
        assertNull(state.error)
    }

    @Test fun cancelledPreparationUnlocksGalleryAndPreservesExistingPages() = runBlocking {
        val state = DetailState()
        state.loadNext { _, _ -> page("next", card("ur")) }
        val error = runCatching { state.prepareDraw { _, _ -> throw CancellationException() } }.exceptionOrNull()
        assertTrue(error is CancellationException)
        assertFalse(state.loading)
        assertNull(state.error)
        assertEquals("next", state.cursor)
        assertEquals("ur", state.items.single().id)
    }
}
