package io.github.silverbullet522.diica

import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.ui.DrawCue
import io.github.silverbullet522.diica.ui.DrawScore
import io.github.silverbullet522.diica.ui.revealedCount
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrawScoreTest {
    private fun cards(vararg tiers: String) =
        tiers.mapIndexed { i, tier -> Item(i.toString(), "Card $i", null, rarity = tier) }

    private fun beats(cards: List<Item>, scale: Float = 1f): List<Pair<Int, DrawCue>> {
        val score = DrawScore(cards, scale)
        val duration = (score.durationMillis * scale).toInt()
        return (0..duration).mapNotNull { ms -> score.advance(ms.toFloat() / duration)?.let { ms to it } }
    }

    @Test fun rareSingleBuildsFor410msAndHitsRightAtTheFaceChange() {
        val cards = cards("UR")
        val sounds = beats(cards)
        assertEquals(listOf("deal", "charge", "ur"), sounds.map { it.second.sample })
        assertEquals(listOf(0.75f, 0.72f, 0.83f), sounds.map { it.second.gain })
        val impact = sounds.last().first
        assertTrue((impact - sounds[1].first) in 409..411)
        assertEquals(0, revealedCount(cards, (impact - 1) / 1800f))
        assertEquals(1, revealedCount(cards, impact / 1800f))
    }

    @Test fun firstHighestCardOwnsTheImpactAndOtherRareCardsUseShortSparks() {
        val cards = cards("R", "UR", "SSＲ", "n", "LR", "Limited", "UR", "SR", "N", "R")
        val sounds = beats(cards)
        assertEquals(listOf("deal", "r", "spark", "charge", "spark", "n", "limited", "spark",
            "spark", "spark", "n", "r"), sounds.map { it.second.sample })
        val impact = sounds.single { it.second.sample == "limited" }.first
        assertEquals(5, revealedCount(cards, impact / 3100f))
        assertEquals(4, revealedCount(cards, (impact - 1) / 3100f))
        assertTrue((impact - sounds.single { it.second.sample == "charge" }.first) in 409..411)
        val flips = sounds.filterNot { it.second.sample == "charge" || it.second.sample == "deal" }
        assertEquals(0.55f, flips.first().second.gain)
        assertEquals(0.18f, flips[3].second.gain)
        assertEquals(0.18f, flips[5].second.gain)
        assertTrue(flips.last().second.gain > flips[5].second.gain)
    }

    @Test fun everyPositionGetsTheSameTimedBuildUpWithSlowAnimatorScaleToo() {
        for (index in 0..9) {
            val cards = List(10) { i -> Item("$i", "", null, rarity = if (i == index) "UR" else "R") }
            for (scale in listOf(1f, 1.5f, 2f)) {
                val sounds = beats(cards, scale)
                val charge = sounds.single { it.second.sample == "charge" }.first
                val impact = sounds.single { it.second.sample == "ur" }.first
                assertTrue((impact - charge) in 409..411)
                assertEquals(index + 1, revealedCount(cards, impact / (3100f * scale)))
            }
        }
    }

    @Test fun normalsAndSuperRaresNeverTriggerAJackpotBuildUp() {
        val common = beats(cards("N", "R", "R", "", "N", "R", "n", "R", "N", "N"))
        assertEquals(11, common.size)
        assertTrue(common.drop(1).all { it.second.sample in setOf("n", "r") && it.second.gain == 0.55f })
        val superRare = beats(cards("SR", "N", "SR", "SR", "N", "R", "N", "N", "N", "N"))
        assertEquals(1, superRare.count { it.second.sample == "sr" })
        assertEquals(2, superRare.count { it.second.sample == "spark" })
        assertTrue(superRare.none { it.second.sample == "charge" })
    }

    @Test fun missedFramesChooseOneImpactAndNeverReplayOldTaps() {
        val score = DrawScore(cards("N", "UR", "N", "R", "N", "R", "N", "R", "N", "UR"))
        assertEquals("deal", score.advance(0f)?.sample)
        assertEquals("ur", score.advance(0.6f)?.sample)
        assertNull(score.advance(0.6f))
        assertNull(score.advance(0.3f))
        assertEquals("spark", score.advance(1f)?.sample)
        assertNull(score.advance(1f))
    }

    @Test fun aLateChargeCannotPlayOverTheHit() {
        val score = DrawScore(cards("UR"))
        score.advance(0f)
        assertNull(score.advance(0.43f))
        assertEquals("ur", score.advance(0.47f)?.sample)
        val fast = beats(cards("UR"), scale = 0.5f)
        assertEquals(listOf("charge", "ur"), fast.map { it.second.sample })
    }

    @Test fun reducedMotionUsesOnlyTheBestCardOrTheCompletionCue() {
        val score = DrawScore(cards("R", "N", "N", "限定", "UR", "l", "N", "N", "N", "N"))
        assertEquals("limited", score.instant(false).sample)
        assertEquals("complete", score.instant(true).sample)
        assertEquals("n", DrawScore(cards("unrecognized")).instant(false).sample)
    }
}
