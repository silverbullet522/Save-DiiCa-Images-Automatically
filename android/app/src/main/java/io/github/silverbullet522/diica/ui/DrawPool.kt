package io.github.silverbullet522.diica.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.silverbullet522.diica.data.Item
import java.util.Locale
import kotlin.random.Random

/** The picker and probability table use the exact same nonempty groups. */
internal class DrawPool(items: List<Item>) {
    class Tier(val rarity: RarityStyle, val weight: Int, val cards: List<Item>)

    val cards = items.associateBy { it.id }.values.toList()
    val size = cards.size
    val tiers: List<Tier> = run {
        val groups = cards.groupBy { rarityStyle(it.rarity) ?: RarityStyle.Normal }
        RarityStyle.entries.mapNotNull { rarity ->
            val weight = when (rarity) {
                RarityStyle.Limited -> 1
                RarityStyle.Ultra -> 3
                RarityStyle.Super -> 12
                RarityStyle.Rare -> 29
                RarityStyle.Normal -> 55
            }
            groups[rarity]?.let { Tier(rarity, weight, it) }
        }
    }
    private val totalWeight = tiers.sumOf { it.weight }

    fun share(tier: Tier) = tier.weight.toFloat() / totalWeight
    fun percentage(tier: Tier): String = String.format(Locale.ROOT, "%.2f", tier.weight * 100.0 / totalWeight)
        .trimEnd('0').trimEnd('.') + "%"

    /** Two integer picks per draw, with replacement at both levels. */
    fun draw(count: Int, nextInt: (Int) -> Int = Random.Default::nextInt): List<Item> {
        require(count == 1 || count == 10)
        require(size > 0)
        return List(count) {
            var ticket = nextInt(totalWeight)
            val group = tiers.first {
                ticket -= it.weight
                ticket < 0
            }
            group.cards[nextInt(group.cards.size)]
        }
    }
}

/** In-memory view of one pack's committed history. Animation and previews never write to disk. */
internal class DrawSession(initial: SavedPack? = null) {
    var counts by mutableStateOf(initial?.counts.orEmpty())
        private set
    val total get() = counts.values.sumOf { it.toLong() }
    val collected get() = counts.keys
    var results by mutableStateOf(emptyList<Item>())
        private set
    var newPositions by mutableStateOf(emptySet<Int>())
        private set
    val added get() = newPositions.size

    var saving by mutableStateOf(false)
    var saveFailed by mutableStateOf(false)
    var cachedPool: DrawPool? = null
    var pending: List<Item>? = null

    fun restore(summary: SavedPack?) {
        counts = summary?.counts.orEmpty()
    }

    fun commit(update: DrawUpdate) {
        counts = update.summary.counts
        newPositions = update.newPositions
        results = update.cards.map { it.item }
        pending = null
        saveFailed = false
    }
}
