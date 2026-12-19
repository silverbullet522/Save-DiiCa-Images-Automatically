package io.github.silverbullet522.diica.ui

import io.github.silverbullet522.diica.data.Item
import kotlin.math.abs

internal data class DrawCue(val sample: String, val gain: Float, val priority: Int = 1, val rate: Float = 1f)

internal fun soundName(item: Item) = (rarityStyle(item.rarity) ?: RarityStyle.Normal).code.lowercase()

private fun flipAt(index: Int, single: Boolean) = revealStart(index, single) + revealDuration(single) / 2f

internal fun revealedCount(cards: List<Item>, progress: Float): Int =
    cards.indices.count { progress >= flipAt(it, cards.size == 1) }

/** One clock for visuals and sound. Keep a single impact, even if several rare cards land together. */
internal class DrawScore(cards: List<Item>, durationScale: Float = 1f) {
    private data class Beat(val at: Float, val cue: DrawCue)

    private val single = cards.size == 1
    val durationMillis = if (single) 1800 else 3100
    private val realMillis = durationMillis * durationScale.coerceAtLeast(0.01f)
    private val tiers = cards.map { rarityStyle(it.rarity) ?: RarityStyle.Normal }
    private val lead = tiers.indices.minBy { tiers[it].ordinal }
    private val highest = tiers[lead]
    private val major = highest == RarityStyle.Limited || highest == RarityStyle.Ultra
    private val impact = flipAt(lead, single)
    private val chargeAt = (impact - CHARGE_MS / realMillis).coerceAtLeast(0f)
    private val accent = DrawCue(soundName(cards[lead]), if (major) 0.83f else 0.74f, priority = 5)
    private val beats = buildList {
        if (!major || chargeAt * realMillis >= 120f) add(Beat(0f, DrawCue("deal", 0.75f)))
        if (major) add(Beat(chargeAt, DrawCue("charge", 0.72f, priority = 3)))
        tiers.forEachIndexed { index, tier ->
            val at = flipAt(index, single)
            val distance = (at - impact) * realMillis
            val special = tier.ordinal <= RarityStyle.Super.ordinal
            val cue = if (single || (special && index == lead)) accent else {
                val gain = when {
                    major && distance in -560f..640f -> 0.18f
                    major && distance in 640f..1150f -> 0.31f
                    highest == RarityStyle.Super && abs(distance) < 370f -> 0.31f
                    special -> 0.43f
                    else -> 0.55f
                }
                DrawCue(if (special) "spark" else soundName(cards[index]), gain)
            }
            add(Beat(at, cue))
        }
    }.sortedBy { it.at }

    private var cursor = 0

    /** A late frame may cross multiple beats. Drop stale taps, never the main hit. */
    fun advance(progress: Float): DrawCue? {
        var next: DrawCue? = null
        while (cursor < beats.size && beats[cursor].at <= progress) {
            val cue = beats[cursor++].cue
            if (next == null || next.priority <= cue.priority) next = cue
        }
        if (next?.sample == "charge") {
            val remaining = (impact - progress) * realMillis
            // Account for a faster system animation scale or a slow frame. Never start a swell over its hit.
            if (remaining < CHARGE_MS / 2) return null
            if (remaining < CHARGE_MS - 35) return next.copy(rate = CHARGE_MS / remaining)
        }
        return next
    }

    fun instant(completed: Boolean) = if (completed) COMPLETE else accent

    companion object {
        private const val CHARGE_MS = 410f
        val COMPLETE = DrawCue("complete", 0.72f, priority = 4)
    }
}
