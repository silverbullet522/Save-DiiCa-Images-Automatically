package io.github.silverbullet522.diica.ui

import io.github.silverbullet522.diica.data.ArtistRecord
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.data.Sources
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

/** IDs can be reused by different catalogues. Keep both fields as a composite key even on disk. */
internal data class DrawKey(val source: String, val packId: String) {
    constructor(pack: Collection) : this(pack.source.name, pack.id)
}

internal data class SavedPack(
    val pack: Collection, val artist: ArtistRecord, val counts: Map<String, Int>,
    val found: Int = counts.size,
) {
    val total = counts.values.sumOf { it.toLong() }
}

internal data class RecordedCard(val item: Item, val copy: Int)
internal data class DrawBatch(val id: Long, val time: Long, val cards: List<RecordedCard>)
internal data class DrawUpdate(val summary: SavedPack, val cards: List<RecordedCard>) {
    val newPositions = cards.indices.filterTo(mutableSetOf()) { cards[it].copy == 1 }
}

/** Record each copy number as it was at draw time, including repeats inside the same batch. */
internal fun recordDraw(
    artist: ArtistRecord, pack: Collection, counts: Map<String, Int>, results: List<Item>,
    catalogue: List<Item>? = null,
): DrawUpdate {
    require(pack.source.name == artist.source.name && (results.size == 1 || results.size == 10))
    val updated = counts.toMutableMap()
    val entries = results.map { card ->
        val copies = Math.addExact(updated[card.id] ?: 0, 1)
        updated[card.id] = copies
        RecordedCard(card, copies)
    }
    // Keep the counts of retired cards if a source edits a pack, but never show more than 100%.
    val found = catalogue?.count { it.id in updated } ?: updated.size
    return DrawUpdate(SavedPack(pack, artist, updated, found), entries)
}

internal enum class AlbumFilter(val label: String) {
    All("全部"), Collected("已收集"), Missing("未收集");

    fun apply(cards: List<Item>, counts: Map<String, Int>): List<Item> = when (this) {
        All -> cards
        Collected -> cards.filter { it.id in counts }
        Missing -> cards.filterNot { it.id in counts }
    }
}

/** Only public metadata and local counts are persisted. No account or API credentials. */
internal object DrawCodec {
    private fun JsonObject.text(field: String) = get(field)?.jsonPrimitive?.contentOrNull

    fun summary(value: SavedPack): String = buildJsonObject {
        val pack = value.pack
        put("artistId", value.artist.id)
        put("artist", value.artist.name)
        put("avatar", value.artist.avatarUri)
        put("title", pack.title)
        put("cover", pack.previewUri)
        put("published", pack.publishedAtMs)
        put("size", pack.itemCount)
        put("found", value.found)
        put("counts", buildJsonObject { value.counts.forEach { (id, copies) -> put(id, copies) } })
    }.toString()

    fun summary(key: DrawKey, raw: String): SavedPack {
        val source = Sources.all.first { it.name == key.source }
        val data = Json.parseToJsonElement(raw).jsonObject
        val id = requireNotNull(data.text("artistId"))
        val artist = ArtistRecord("${key.source}:$id", source, id, requireNotNull(data.text("artist")), data.text("avatar"))
        val pack = Collection(source, key.packId, requireNotNull(data.text("title")), id, artist.name,
            data.getValue("size").jsonPrimitive.int, data["published"]?.jsonPrimitive?.longOrNull,
            data.text("cover"), artist.avatarUri)
        val counts = data.getValue("counts").jsonObject.mapValues { (_, v) -> v.jsonPrimitive.int.also { require(it > 0) } }
        val found = data["found"]?.jsonPrimitive?.int ?: counts.size
        require(found in 0..counts.size)
        return SavedPack(pack, artist, counts, found)
    }

    private fun card(value: Item, copy: Int? = null) = buildJsonObject {
        put("id", value.id)
        put("title", value.title)
        put("rarity", value.rarity)
        if (copy != null) put("copy", copy) else {
            put("uri", value.uri)
            put("small", value.smallUri)
            put("medium", value.mediumUri)
            put("kind", value.kind)
            put("back", value.backUri)
            put("backSmall", value.backSmallUri)
            put("backMedium", value.backMediumUri)
        }
    }

    private fun item(data: JsonObject) = Item(requireNotNull(data.text("id")), requireNotNull(data.text("title")),
        data.text("uri"), data.text("small"), data.text("medium"), data.text("kind"), data.text("rarity"),
        data.text("back"), data.text("backSmall"), data.text("backMedium"))

    fun catalog(cards: List<Item>): String = buildJsonArray { cards.forEach { add(card(it)) } }.toString()
    fun catalog(raw: String): List<Item> = Json.parseToJsonElement(raw).jsonArray.map { item(it.jsonObject) }

    fun batch(cards: List<RecordedCard>): String =
        buildJsonArray { cards.forEach { add(card(it.item, it.copy)) } }.toString()

    fun batch(raw: String): List<RecordedCard> = Json.parseToJsonElement(raw).jsonArray.map {
        val data = it.jsonObject
        RecordedCard(item(data), data.getValue("copy").jsonPrimitive.int.also { n -> require(n > 0) })
    }.also { require(it.size == 1 || it.size == 10) }
}
