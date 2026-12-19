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

    private val unique = items.associateBy { it.id }
    val size = unique.size
    val tiers: List<Tier> = run {
        val groups = unique.values.groupBy { rarityStyle(it.rarity) ?: RarityStyle.Normal }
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

/** Lives in the activity view model, per pack. Neither selections nor downloads are involved. */
internal class DrawSession {
    var total by mutableStateOf(0L)
        private set
    var collected by mutableStateOf(emptySet<String>())
        private set
    var results by mutableStateOf(emptyList<Item>())
        private set
    var newPositions by mutableStateOf(emptySet<Int>())
        private set
    val added get() = newPositions.size

    fun draw(pool: DrawPool, count: Int) {
        val cards = pool.draw(count)
        val updated = collected.toMutableSet()
        newPositions = cards.indices.filterTo(mutableSetOf()) { updated.add(cards[it].id) }
        collected = updated
        total += cards.size
        results = cards
    }
}
