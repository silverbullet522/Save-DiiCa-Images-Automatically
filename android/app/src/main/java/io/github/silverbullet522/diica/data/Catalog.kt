package io.github.silverbullet522.diica.data

import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

const val PEYTON_ID = "qR6FpI2MuESuYgcuyjQlfn5Bjlw2"

data class ArtistRecord(
    val key: String,
    val source: Source,
    val id: String,
    val name: String,
    val avatarUri: String?,
)

/** One record per artist; ペイトン尚未, LIELLA and LIYUU lead, the rest by name. */
fun orderArtists(artists: List<Artist>): List<ArtistRecord> {
    val records = LinkedHashMap<String, ArtistRecord>()
    for (artist in artists) {
        val sourceName = artist.source.name
        val name = when (sourceName) {
            "Liella" -> "LIELLA"
            "Liyuu" -> "LIYUU"
            else -> artist.name
        }
        val key = "$sourceName:${artist.id}"
        records.getOrPut(key) { ArtistRecord(key, artist.source, artist.id, name, artist.avatarUri) }
    }
    fun rank(artist: ArtistRecord): Int = when {
        artist.source.name == "DiiCa" && artist.id == PEYTON_ID -> 0
        artist.source.name == "Liella" -> 1
        artist.source.name == "Liyuu" -> 2
        else -> 3
    }
    return records.values.sortedWith(compareBy({ rank(it) }, { if (rank(it) < 3) "" else it.name.lowercase() }))
}

/** Search display names without changing their spelling or catalog order. */
fun filterArtists(artists: List<ArtistRecord>, query: String): List<ArtistRecord> {
    fun normalized(text: String) =
        Normalizer.normalize(text, Normalizer.Form.NFKC).lowercase().filterNot { it.isWhitespace() }
    val term = normalized(query)
    return if (term.isEmpty()) artists else artists.filter { term in normalized(it.name) }
}

/** Counts and results come from the same search, even while sources are still loading. */
data class ArtistResults(val all: List<ArtistRecord>, val favorites: List<ArtistRecord>)

fun artistResults(artists: List<ArtistRecord>, query: String, favoriteKeys: Set<String>): ArtistResults {
    val matches = filterArtists(artists, query)
    return ArtistResults(matches, matches.filter { it.key in favoriteKeys })
}

/** Newest public date first; undated packs last. */
fun sortPacks(packs: List<Collection>): List<Collection> =
    packs.sortedWith(compareBy<Collection>({ it.publishedAtMs == null }, { -(it.publishedAtMs ?: 0L) },
        { it.title.lowercase() }, { it.id }))

val KIND_LABELS = mapOf("video" to "视频", "audio" to "音频")

private val RARITY_ORDER = listOf("リミテッド", "Limited", "ウルトラレア", "Ultra Rare", "スーパーレア",
    "Super Rare", "レア", "Rare", "ノーマル", "Normal")

/** Distinct rarity names, rarest first; unknown names keep their first-seen order. */
fun orderRarities(names: Iterable<String?>): List<String> {
    val seen = names.filterNotNull().filter { it.isNotEmpty() }.distinct()
    return RARITY_ORDER.filter { it in seen } + seen.filter { it !in RARITY_ORDER }
}

fun itemMatches(item: Item, kind: String?, rarity: String?): Boolean =
    (kind == null || item.kind == kind) && (rarity == null || item.rarity == rarity)

private val DATE_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

fun formatPublicDate(timestampMs: Long?): String {
    if (timestampMs == null) return "—"
    return runCatching {
        Instant.ofEpochMilli(timestampMs).atZone(ZoneId.systemDefault()).format(DATE_TIME)
    }.getOrDefault("—")
}
