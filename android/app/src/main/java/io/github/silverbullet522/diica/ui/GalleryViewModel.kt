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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    /** Resume at the last complete page. Closing the draw screen cancels its extra requests. */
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
    private val drawStore = AppGraph.drawStore
    private val draws = HashMap<DrawKey, DrawSession>()
    private val drawDetails = HashMap<DrawKey, DetailState>()
    internal var savedDraws by mutableStateOf(emptyMap<DrawKey, SavedPack>())
        private set
    internal var readingDraws by mutableStateOf(false)
        private set
    internal var drawReadError by mutableStateOf(false)
        private set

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
        reloadDraws()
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

    internal fun reloadDraws() {
        if (readingDraws) return
        readingDraws = true
        drawReadError = false
        viewModelScope.launch {
            try {
                savedDraws = withContext(Dispatchers.IO) { drawStore.summaries() }
                draws.forEach { (key, session) -> session.restore(savedDraws[key]) }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Preserve an unreadable database and keep new writes disabled until a successful read.
                drawReadError = true
            } finally {
                readingDraws = false
            }
        }
    }

    internal fun drawSession(key: DrawKey) = draws.getOrPut(key) { DrawSession(savedDraws[key]) }
    internal fun drawDetail(key: DrawKey) = drawDetails.getOrPut(key) { DetailState() }
    internal suspend fun savedPool(key: DrawKey) = withContext(Dispatchers.IO) { drawStore.catalog(key) }
    internal suspend fun drawHistory(key: DrawKey, before: Long) = withContext(Dispatchers.IO) {
        drawStore.history(key, before)
    }

    internal suspend fun prepareDraw(pack: Collection) = drawDetail(DrawKey(pack)).prepareDraw { cursor, seen ->
        api.detailPage(pack, cursor, seen, limit = 24)
    }

    /** Commit before revealing. A failed write can be retried with exactly the same cards. */
    internal fun saveDraw(artist: ArtistRecord, pack: Collection, pool: DrawPool, count: Int) {
        val key = DrawKey(pack)
        val session = drawSession(key)
        if (readingDraws || drawReadError || session.saving) return
        val cards = session.pending ?: pool.draw(count)
        session.pending = cards
        session.saving = true
        session.saveFailed = false
        val time = System.currentTimeMillis()
        val cache = session.cachedPool !== pool
        viewModelScope.launch {
            try {
                val update = withContext(Dispatchers.IO) { drawStore.save(artist, pack, pool, cards, time, cache) }
                session.cachedPool = pool
                savedDraws = savedDraws + (key to update.summary)
                session.commit(update)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                session.saveFailed = true
            } finally {
                session.saving = false
            }
        }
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
