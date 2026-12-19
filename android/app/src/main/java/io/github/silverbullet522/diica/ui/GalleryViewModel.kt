package io.github.silverbullet522.diica.ui

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.silverbullet522.diica.AppGraph
import io.github.silverbullet522.diica.data.Artist
import io.github.silverbullet522.diica.data.ArtistRecord
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Detail
import io.github.silverbullet522.diica.data.DetailPage
import io.github.silverbullet522.diica.data.DownloadException
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.data.Sources
import io.github.silverbullet522.diica.data.orderArtists
import io.github.silverbullet522.diica.data.sortPacks
import io.github.silverbullet522.diica.data.itemMatches
import io.github.silverbullet522.diica.download.DownloadCenter
import io.github.silverbullet522.diica.download.DownloadJob
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Cards of one pack, loaded page by page with the API cursor. */
class DetailState {
    var header by mutableStateOf<Detail?>(null)
    val items = mutableStateListOf<Item>()
    var cursor: String? = null
    val seenCursors = mutableSetOf<String>()
    var complete by mutableStateOf(false)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    private fun add(page: List<Item>) {
        val positions = items.withIndex().associate { (index, item) -> item.id to index }
        for (item in page.associateBy { it.id }.values) {
            val index = positions[item.id]
            if (index != null) items[index] = item else items += item
        }
    }

    internal suspend fun loadNext(fetch: suspend (String?, MutableSet<String>) -> DetailPage) {
        if (loading || complete) return
        loading = true
        error = null
        val seen = seenCursors.toMutableSet()
        try {
            val page = fetch(cursor, seen)
            add(page.detail.items)
            header = page.detail
            cursor = page.nextCursor
            seenCursors.clear()
            seenCursors += seen
            complete = page.nextCursor == null
        } catch (e: CancellationException) {
            throw e
        } catch (e: DownloadException) {
            error = e.message ?: "卡包读取失败"
        } catch (e: Exception) {
            error = "意外错误：${e.message ?: e}"
        } finally {
            loading = false
        }
    }

    /** Join a page already being fetched by the gallery, then resume at its cursor.
     * Only the screen that opened the pool owns the extra requests. Closing it cancels them. */
    internal suspend fun prepareDraw(fetch: suspend (String?, MutableSet<String>) -> DetailPage): DrawPool? {
        while (!complete) {
            if (loading) snapshotFlow { loading }.first { !it } else loadNext(fetch)
            if (error != null) return null
        }
        return DrawPool(items)
    }
}

/** An artist's packs, read when the artist is first opened. */
class PackListState {
    var packs by mutableStateOf<List<Collection>?>(null)
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

data class Filter(val kind: String? = null, val rarity: String? = null) {
    val active get() = kind != null || rarity != null
}

class GalleryViewModel(application: Application) : AndroidViewModel(application) {
    private val api = AppGraph.api
    private val catalog = LinkedHashMap<String, List<Artist>>()
    /** Observable, so a page restored before its artist's packs arrive updates when they do. */
    private val packLists = mutableStateMapOf<String, PackListState>()
    /** What a page sees before its artist's packs are requested; never changed. */
    private val notRequested = PackListState()
    private var catalogGeneration = 0
    private val details = HashMap<String, DetailState>()
    private val draws = HashMap<String, DrawSession>()

    var artists by mutableStateOf<List<ArtistRecord>>(emptyList())
        private set
    var catalogLoading by mutableStateOf(false)
        private set
    var catalogErrors by mutableStateOf<Map<String, String>>(emptyMap())
        private set

    /** Selected pack IDs by artist key, and selected card IDs by pack ID. */
    val selectedPacks = mutableStateMapOf<String, Set<String>>()
    val selectedItems = mutableStateMapOf<String, Set<String>>()
    val filters = mutableStateMapOf<String, Filter>()
    val download = DownloadCenter.status

    var saveTree by mutableStateOf(AppGraph.saveTree)
        private set

    init {
        refreshCatalog()
    }

    fun refreshCatalog() {
        if (catalogLoading) return
        catalogLoading = true
        catalogErrors = emptyMap()
        catalogGeneration += 1
        packLists.clear()
        viewModelScope.launch {
            for (source in Sources.all) {
                try {
                    catalog[source.name] = api.listArtists(source)
                    artists = orderArtists(catalog.values.flatten())
                } catch (e: CancellationException) {
                    throw e
                } catch (e: DownloadException) {
                    catalogErrors = catalogErrors + (source.name to (e.message ?: "未知错误"))
                } catch (e: Exception) {
                    catalogErrors = catalogErrors + (source.name to "意外错误：${e.message ?: e}")
                }
            }
            catalogLoading = false
        }
    }

    fun artist(key: String): ArtistRecord? = artists.firstOrNull { it.key == key }

    fun pack(artistKey: String, id: String): Collection? = packList(artistKey).packs?.firstOrNull { it.id == id }

    /** Safe to call while composing: it only reads; requestPacks adds the entry. */
    fun packList(artistKey: String): PackListState = packLists[artistKey] ?: notRequested

    /** Read the artist's packs once; later visits reuse them until the list is refreshed. */
    fun requestPacks(artistKey: String) {
        val artist = artist(artistKey) ?: return
        val state = packLists.getOrPut(artistKey) { PackListState() }
        if (state.loading || state.packs != null) return
        state.loading = true
        state.error = null
        val generation = catalogGeneration
        viewModelScope.launch {
            try {
                val rows = sortPacks(api.listCollections(artist.source, artist.id))
                if (generation == catalogGeneration) state.packs = rows
            } catch (e: CancellationException) {
                throw e
            } catch (e: DownloadException) {
                state.error = e.message
            } catch (e: Exception) {
                state.error = "意外错误：${e.message ?: e}"
            } finally {
                state.loading = false
            }
        }
    }

    fun detailState(packId: String): DetailState = details.getOrPut(packId) { DetailState() }

    fun requestNextPage(pack: Collection) {
        val state = detailState(pack.id)
        if (state.loading || state.complete) return
        viewModelScope.launch {
            state.loadNext { cursor, seen -> api.detailPage(pack, cursor, seen, limit = 24) }
        }
    }

    internal fun drawSession(packId: String) = draws.getOrPut(packId) { DrawSession() }

    internal suspend fun prepareDraw(pack: Collection) = detailState(pack.id).prepareDraw { cursor, seen ->
        api.detailPage(pack, cursor, seen, limit = 24)
    }

    fun visibleItems(packId: String): List<Item> {
        val filter = filters[packId] ?: Filter()
        return detailState(packId).items.filter { itemMatches(it, filter.kind, filter.rarity) }
    }

    fun togglePack(artistKey: String, packId: String) {
        val current = selectedPacks[artistKey].orEmpty()
        selectedPacks[artistKey] = if (packId in current) current - packId else current + packId
    }

    fun toggleItem(packId: String, itemId: String) {
        val current = selectedItems[packId].orEmpty()
        selectedItems[packId] = if (itemId in current) current - itemId else current + itemId
    }

    fun downloadPacks(packs: List<Collection>) {
        if (packs.isNotEmpty()) DownloadCenter.start(getApplication(), DownloadJob.Packs(packs))
    }

    fun downloadItems(pack: Collection, items: List<Item>) {
        if (items.isEmpty()) return
        val state = detailState(pack.id)
        DownloadCenter.start(getApplication(),
            DownloadJob.Cards(state.header?.collection ?: pack, items, state.items.toList()))
    }

    fun cancelDownload() = DownloadCenter.cancel(getApplication())
    fun dismissDownload() = DownloadCenter.dismiss()
    fun hideFailures() = DownloadCenter.hideFailures()

    fun chooseSaveTree(uri: Uri) {
        AppGraph.saveTree = uri
        saveTree = AppGraph.saveTree
    }

    /** Re-check the stored folder, whose permission can be revoked outside the app. */
    fun refreshSaveTree(): Uri? = AppGraph.saveTree.also { saveTree = it }
}
