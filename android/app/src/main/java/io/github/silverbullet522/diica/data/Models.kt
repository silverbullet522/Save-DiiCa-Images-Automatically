package io.github.silverbullet522.diica.data

/** Public collection data, mirroring downloader.py. */

const val DIICA_ENDPOINT = "https://diica.api.utoniq.com/graphql"
const val UTONIQ_ENDPOINT = "https://api.utoniq.com/graphql"

data class Source(
    val name: String,
    val endpoint: String,
    val artistId: String? = null,
    /**
     * Sent as x-utoniq-application-key, as the official app does. Without it the DiiCa
     * API answers with an old 2020-2022 data set instead of the current collections.
     */
    val applicationKey: String? = null,
)

object Sources {
    val DiiCa = Source("DiiCa", DIICA_ENDPOINT, applicationKey = "diica")
    val Liella = Source("Liella", UTONIQ_ENDPOINT, "jqC953f59ThhTrHQN1D7yVyATII2")
    val Liyuu = Source("Liyuu", UTONIQ_ENDPOINT, "WtykYOWcQXgrmMokHJPtZy6Z3Hf1")
    val all = listOf(DiiCa, Liella, Liyuu)
}

data class Artist(val source: Source, val id: String, val name: String, val avatarUri: String? = null)

data class Collection(
    val source: Source,
    val id: String,
    val title: String,
    val artistId: String,
    val artist: String,
    val itemCount: Int,
    val publishedAtMs: Long? = null,
    val previewUri: String? = null,
    val artistAvatarUri: String? = null,
)

data class Item(
    val id: String,
    val title: String,
    val uri: String?,
    val smallUri: String? = null,
    val mediumUri: String? = null,
    /** "audio", "video", "wallpaper" or "merch". */
    val kind: String? = null,
    val rarity: String? = null,
    val backUri: String? = null,
    val backSmallUri: String? = null,
    val backMediumUri: String? = null,
)

data class Detail(
    val collection: Collection,
    val description: String,
    val coverUri: String?,
    val items: List<Item>,
)

data class DetailPage(val detail: Detail, val nextCursor: String?)

class DownloadStats(var saved: Int = 0, var skipped: Int = 0, var failed: Int = 0)

/** An API, data, or image error suitable for display to the user. */
class DownloadException(message: String, cause: Throwable? = null) : Exception(message, cause)
