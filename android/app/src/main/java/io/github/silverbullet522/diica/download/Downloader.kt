package io.github.silverbullet522.diica.download

import io.github.silverbullet522.diica.data.Api
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Detail
import io.github.silverbullet522.diica.data.DownloadException
import io.github.silverbullet522.diica.data.DownloadStats
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.data.await
import io.github.silverbullet522.diica.data.describe
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import okhttp3.OkHttpClient
import okhttp3.Request

typealias Progress = (message: String, done: Int, total: Int) -> Unit

/** Saves packs and cards with the desktop app's folder layout, skip and retry rules. */
class Downloader(
    private val client: OkHttpClient,
    private val api: Api,
    private val pause: suspend (attempt: Int) -> Unit = { attempt -> delay(attempt * 1000L) },
    private val fetchDetail: suspend (Collection) -> Detail = { api.detail(it) },
) {
    private val indexJson = Json { prettyPrint = true; prettyPrintIndent = " " }

    /** Return true if saved, false if an existing image was skipped. */
    suspend fun downloadImage(uri: String, folder: StorageFolder, base: String): Boolean {
        if (folder.savedVariant(base) != null) return false
        if (!uri.startsWith("https://")) throw DownloadException("图片链接不是 HTTPS 地址。")
        val job = currentCoroutineContext()[Job]
        for (attempt in 1..3) {
            currentCoroutineContext().ensureActive()
            try {
                val request = Request.Builder().url(uri).header("Accept", "image/*").build()
                client.newCall(request).await().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val mime = response.body.contentType()?.let { "${it.type}/${it.subtype}" }?.lowercase() ?: ""
                    val extension = IMAGE_EXTENSIONS[mime]
                        ?: throw DownloadException("图片服务器返回了不支持的格式：$mime")
                    val name = base + extension
                    if ((folder.fileSize(name) ?: 0L) > 0L) return false
                    val expected = response.header("Content-Length")?.toLongOrNull()
                    folder.write(name) { output ->
                        var size = 0L
                        val buffer = ByteArray(64 * 1024)
                        response.body.byteStream().use { input ->
                            while (true) {
                                if (job?.isActive == false) throw CancellationException()
                                val read = input.read(buffer)
                                if (read < 0) break
                                output.write(buffer, 0, read)
                                size += read
                            }
                        }
                        if (size == 0L) throw DownloadException("图片服务器返回了空文件。")
                        if (expected != null && size != expected) throw DownloadException("图片下载不完整。")
                    }
                    return true
                }
            } catch (e: DownloadException) {
                if (attempt == 3) throw e
            } catch (e: IOException) {
                if (attempt == 3) throw DownloadException("图片下载失败：${describe(e)}", e)
            }
            pause(attempt)
        }
        throw IllegalStateException("retry loop ended unexpectedly")
    }

    private fun writeDescription(folder: StorageFolder, value: String): Boolean {
        if (folder.fileSize("description.txt") != null) return false
        folder.write("description.txt") { it.write(value.toByteArray(Charsets.UTF_8)) }
        return true
    }

    private fun packFolder(root: StorageFolder, collection: Collection): StorageFolder =
        collectionPath(collection).fold(root) { folder, name ->
            folder.subfolder(name, create = true) ?: throw IOException("无法创建文件夹：$name")
        }

    private fun readBackIndex(folder: StorageFolder?): MutableMap<String, String> {
        val text = folder?.readText(BACK_INDEX) ?: return mutableMapOf()
        val backs = runCatching { (Json.parseToJsonElement(text) as? JsonObject)?.get("backs") as? JsonObject }
            .getOrNull() ?: return mutableMapOf()
        return backs.mapNotNull { (digest, name) -> (name as? JsonPrimitive)?.contentOrNull?.let { digest to it } }
            .toMap(LinkedHashMap())
    }

    private fun writeBackIndex(folder: StorageFolder, index: Map<String, String>) {
        val text = indexJson.encodeToString(JsonObject.serializer(), buildJsonObject {
            put("version", 1)
            putJsonObject("backs") { index.forEach { (digest, name) -> put(digest, name) } }
        })
        folder.write(BACK_INDEX) { it.write(text.toByteArray(Charsets.UTF_8)) }
    }

    /**
     * Save each distinct card back once, in the pack's 卡背 folder; returns (done, total).
     *
     * Backs are grouped by the bytes of their small preview (identical designs are
     * identical files) and named after what sets their cards apart. backs.json remembers
     * which designs are saved so reruns and selected-card downloads never store one twice.
     */
    private suspend fun saveBacks(
        items: List<Item>,
        packFolder: StorageFolder,
        progress: Progress,
        stats: DownloadStats,
        doneBefore: Int,
        totalBefore: Int,
    ): Pair<Int, Int> {
        var done = doneBefore
        var total = totalBefore
        val cards = items.filter { it.backUri != null }
        if (cards.isEmpty()) return done to total
        currentCoroutineContext().ensureActive()
        total += 1
        progress("读取卡背：${cards.size} 张卡", done, total)
        val digests = try {
            coroutineScope {
                val permits = Semaphore(4)
                cards.map { item ->
                    async {
                        permits.withPermit {
                            md5(api.previewBytes(item.backSmallUri ?: item.backMediumUri ?: item.backUri!!))
                        }
                    }
                }.awaitAll()
            }
        } catch (e: DownloadException) {
            // All or nothing, so a partial grouping never produces inconsistent names.
            stats.failed += 1
            progress("失败：卡背分组（${e.message}）", done + 1, total)
            return done + 1 to total
        }
        val groups = LinkedHashMap<String, MutableList<Item>>()
        cards.zip(digests).forEach { (item, key) -> groups.getOrPut(key) { mutableListOf() } += item }
        done += 1
        total += groups.size
        var folder = packFolder.subfolder(BACK_FOLDER, create = false)
        val index = readBackIndex(folder)
        index.entries.removeAll { (_, name) -> (folder?.fileSize(name) ?: 0L) <= 0L }
        val taken = index.values.map { it.substringBeforeLast('.').lowercase() }.toMutableSet()
        val bases = backBases(groups)
        for ((key, members) in groups) {
            currentCoroutineContext().ensureActive()
            val known = index[key]
            if (known != null) {
                stats.skipped += 1
                done += 1
                progress("已跳过：${known.substringBeforeLast('.')}", done, total)
                continue
            }
            val backs = folder ?: packFolder.subfolder(BACK_FOLDER, create = true)!!.also { folder = it }
            val name = freeName(bases.getValue(key), backs, taken)
            val message = try {
                val saved = downloadImage(members[0].backUri!!, backs, name)
                if (saved) stats.saved += 1 else stats.skipped += 1
                backs.savedVariant(name)?.let {
                    index[key] = it
                    writeBackIndex(backs, index)
                }
                "${if (saved) "已保存" else "已跳过"}：$name"
            } catch (e: DownloadException) {
                stats.failed += 1
                "失败：$name（${e.message}）"
            }
            done += 1
            progress(message, done, total)
        }
        return done to total
    }

    /** The first free name for base, numbered on clashes. */
    private fun freeName(base: String, folder: StorageFolder, taken: MutableSet<String>): String {
        var name = base
        var number = 2
        while (name.lowercase() in taken || folder.savedVariant(name) != null) {
            name = "$base $number"
            number += 1
        }
        taken += name.lowercase()
        return name
    }

    /**
     * Save the requested card fronts and their distinct backs, without cover or description.
     * context is the pack's cards in order (or a loaded prefix), so repeated titles get the
     * same numbered names as in a full-pack download.
     */
    suspend fun downloadSelectedItems(
        collection: Collection,
        items: List<Item>,
        root: StorageFolder,
        progress: Progress,
        context: List<Item> = emptyList(),
    ): DownloadStats {
        val folder = packFolder(root, collection)
        val names = cardFileNames(context + items)
        val stats = DownloadStats()
        val total = items.size
        items.forEachIndexed { index, item ->
            currentCoroutineContext().ensureActive()
            val name = names.getValue(item.id)
            val message = if (item.uri == null) {
                stats.failed += 1
                "缺少图片链接：$name"
            } else {
                try {
                    val saved = downloadImage(item.uri, folder, name)
                    if (saved) stats.saved += 1 else stats.skipped += 1
                    "${if (saved) "已保存" else "已跳过"}：$name"
                } catch (e: DownloadException) {
                    stats.failed += 1
                    "失败：$name（${e.message}）"
                }
            }
            progress(message, index + 1, total)
        }
        saveBacks(items, folder, progress, stats, items.size, total)
        return stats
    }

    suspend fun downloadCollections(
        collections: List<Collection>,
        root: StorageFolder,
        progress: Progress,
    ): DownloadStats {
        var total = collections.sumOf { it.itemCount + 2 }
        var completed = 0
        val stats = DownloadStats()
        for (collection in collections) {
            currentCoroutineContext().ensureActive()
            progress("读取卡包：${collection.title}", completed, total)
            val detail = fetchDetail(collection)
            val folder = packFolder(root, detail.collection)
            if (writeDescription(folder, detail.description)) stats.saved += 1 else stats.skipped += 1
            completed += 1
            progress("保存描述：${detail.collection.title}", completed, total)
            val names = cardFileNames(detail.items)
            val images = listOf("cover" to detail.coverUri) + detail.items.map { names.getValue(it.id) to it.uri }
            for ((name, uri) in images) {
                currentCoroutineContext().ensureActive()
                val message = if (uri == null) {
                    stats.failed += 1
                    "缺少图片链接：$name"
                } else {
                    try {
                        val saved = downloadImage(uri, folder, name)
                        if (saved) stats.saved += 1 else stats.skipped += 1
                        "${if (saved) "已保存" else "已跳过"}：$name"
                    } catch (e: DownloadException) {
                        stats.failed += 1
                        "失败：$name（${e.message}）"
                    }
                }
                completed += 1
                progress(message, completed, total)
            }
            // Some collections contain fewer preview items than their itemCount.
            completed += maxOf(0, collection.itemCount - detail.items.size)
            val (done, newTotal) = saveBacks(detail.items, folder, progress, stats, completed, total)
            completed = done
            total = newTotal
        }
        return stats
    }

    private fun md5(bytes: ByteArray): String =
        MessageDigest.getInstance("MD5").digest(bytes).joinToString("") { "%02x".format(it) }
}
