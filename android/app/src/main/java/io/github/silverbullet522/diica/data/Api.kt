package io.github.silverbullet522.diica.data

import java.io.ByteArrayOutputStream
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response

private const val COLLECTIONS_QUERY = """
query PublicCollections(${'$'}artistId: ID, ${'$'}pageInput: PageInputDate) {
  userCollections(artistId: ${'$'}artistId, pageInput: ${'$'}pageInput) {
    edges {
      node {
        ... on Collection {
          id
          title
          artist { id displayName avatar { mediumUri uri } }
          itemCount
          startedAt
          thumbnail { mediumUri uri }
        }
      }
    }
    pageInfo { hasNextPage endCursor }
  }
}
"""

/** The artists the official DiiCa app lists on its home screen. */
private const val ORGANIZATION_ARTISTS_QUERY = "query OrganizationArtists { organization { topDisplayArtistIds } }"

private const val ARTIST_FIELDS = "id displayName avatar { mediumUri uri }"

private const val DETAIL_QUERY = """
query PublicCollectionDetail(${'$'}collectionId: ID!, ${'$'}pageInput: PageInput) {
  collection(id: ${'$'}collectionId) {
    id
    title
    description
    startedAt
    artist { id displayName }
    thumbnail { mediumUri uri }
    itemCount
    collectionItems(pageInput: ${'$'}pageInput) {
      edges {
        node {
          ... on CollectionItem {
            id
            item {
              id
              title
              type
              rarity { name }
              thumbnail {
                front { smallUri mediumUri uri }
                back { smallUri mediumUri uri }
              }
            }
          }
        }
      }
      pageInfo { hasNextPage endCursor }
    }
  }
}
"""

private val RETRY_CODES = setOf(429, 500, 502, 503, 504)

/** Runs the call without blocking a thread and cancels it with the coroutine. */
suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    continuation.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onFailure(call: Call, e: IOException) {
            continuation.resumeWithException(e)
        }

        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) continuation.resume(response) else response.close()
        }
    })
}

internal fun describe(error: Throwable): String = error.message ?: error.javaClass.simpleName

/** The public GraphQL API: paging, retries and the error messages of the desktop app. */
class Api(
    private val client: OkHttpClient,
    private val pause: suspend (attempt: Int) -> Unit = { attempt -> delay(attempt * 1000L) },
) {
    suspend fun graphql(source: Source, query: String, variables: JsonObject): JsonObject {
        val body = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }.toString().toRequestBody("application/json".toMediaType())
        val request = Request.Builder().url(source.endpoint).post(body)
            .header("Accept", "application/json")
            .apply { source.applicationKey?.let { header("x-utoniq-application-key", it) } }
            .build()
        var text: String? = null
        for (attempt in 1..3) {
            currentCoroutineContext().ensureActive()
            try {
                client.newCall(request).await().use { response ->
                    when {
                        response.code == 401 || response.code == 403 ->
                            throw DownloadException("公开接口要求登录或访问规则已更改。")
                        response.isSuccessful -> text = response.body.string()
                        response.code !in RETRY_CODES || attempt == 3 ->
                            throw DownloadException("接口请求失败：HTTP ${response.code}")
                    }
                }
            } catch (e: IOException) {
                if (attempt == 3) throw DownloadException("无法连接 ${source.name} 接口：${describe(e)}", e)
            }
            if (text != null) break
            pause(attempt)
        }
        val payload = try {
            Json.parseToJsonElement(text!!)
        } catch (e: IllegalArgumentException) {
            throw DownloadException("${source.name} 接口返回了无法解析的数据。", e)
        }
        val root = payload as? JsonObject ?: throw DownloadException("${source.name} 接口返回格式不正确。")
        val errors = root["errors"]
        if (errors is JsonArray && errors.isNotEmpty()) {
            val message = (errors[0] as? JsonObject).text("message") ?: "未知错误"
            throw DownloadException("${source.name} 接口错误：${message.take(160)}")
        }
        return root["data"] as? JsonObject ?: throw DownloadException("${source.name} 接口没有返回数据。")
    }

    /**
     * The artists a source shows: DiiCa's official home list, or a source's single artist.
     * Names and avatars come from batches of aliased artist(id) lookups; an ID the server
     * no longer knows (a removed artist) comes back null and is left out.
     */
    suspend fun listArtists(source: Source): List<Artist> {
        val ids = if (source.artistId != null) {
            listOf(source.artistId)
        } else {
            val data = graphql(source, ORGANIZATION_ARTISTS_QUERY, buildJsonObject { })
            val listed = (data["organization"] as? JsonObject)?.get("topDisplayArtistIds") as? JsonArray
                ?: throw DownloadException("${source.name} 艺人列表格式已更改。")
            listed.mapNotNull { (it as? JsonPrimitive)?.contentOrNull?.takeIf(String::isNotEmpty) }.distinct()
        }
        val artists = mutableListOf<Artist>()
        for (batch in ids.chunked(20)) {
            val declarations = batch.indices.joinToString(", ") { "\$a$it: ID!" }
            val fields = batch.indices.joinToString(" ") { "a$it: artist(id: \$a$it) { $ARTIST_FIELDS }" }
            val variables = buildJsonObject { batch.forEachIndexed { index, id -> put("a$index", id) } }
            val data = graphql(source, "query PublicArtists($declarations) { $fields }", variables)
            batch.forEachIndexed { index, id ->
                val node = data["a$index"] as? JsonObject ?: return@forEachIndexed
                val avatar = node.obj("avatar")
                artists += Artist(source, id, node.text("displayName") ?: "未知艺人",
                    avatar.text("mediumUri") ?: avatar.text("uri"))
            }
        }
        return artists
    }

    /** Public collections of one artist (artistId, by default the source's), or all of them. */
    suspend fun listCollections(source: Source, artistId: String? = source.artistId): List<Collection> {
        val collections = LinkedHashMap<String, Collection>()
        val seen = mutableSetOf<String>()
        var cursor: String? = null
        while (true) {
            currentCoroutineContext().ensureActive()
            val variables = buildJsonObject {
                if (artistId != null) put("artistId", artistId) else put("artistId", JsonNull)
                put("pageInput", buildJsonObject {
                    put("limit", 20)
                    cursor?.let { put("cursor", it) }
                })
            }
            val data = graphql(source, COLLECTIONS_QUERY, variables)
            val connection = data["userCollections"] as? JsonObject
            val edges = connection?.get("edges") as? JsonArray
            if (connection == null || edges == null) throw DownloadException("${source.name} 卡包列表格式已更改。")
            for (edge in edges) {
                val node = (edge as? JsonObject).obj("node")
                val artist = node.obj("artist")
                val id = node.text("id") ?: continue
                val thumbnail = node.obj("thumbnail")
                val avatar = artist.obj("avatar")
                collections[id] = Collection(
                    source = source,
                    id = id,
                    title = node.text("title") ?: "未命名卡包",
                    artistId = artist.text("id") ?: "",
                    artist = artist.text("displayName") ?: "未知艺人",
                    itemCount = node.count("itemCount"),
                    publishedAtMs = timestampMs(node?.get("startedAt")),
                    previewUri = thumbnail.text("mediumUri") ?: thumbnail.text("uri"),
                    artistAvatarUri = avatar.text("mediumUri") ?: avatar.text("uri"),
                )
            }
            cursor = pageInfo(connection, seen)
            if (cursor == null) {
                return collections.values.sortedWith(
                    compareBy<Collection>({ it.artist.lowercase() }, { it.publishedAtMs == null },
                        { -(it.publishedAtMs ?: 0L) }, { it.title.lowercase() }, { it.id }))
            }
            if (edges.isEmpty()) throw DownloadException("卡包列表还有下一页，但当前页为空。")
        }
    }

    /** One public card page; the caller keeps cursors between requests. */
    suspend fun detailPage(
        collection: Collection,
        cursor: String? = null,
        seenCursors: MutableSet<String> = mutableSetOf(),
        limit: Int = 24,
    ): DetailPage {
        currentCoroutineContext().ensureActive()
        val variables = buildJsonObject {
            put("collectionId", collection.id)
            put("pageInput", buildJsonObject {
                put("limit", limit)
                cursor?.let { put("cursor", it) }
            })
        }
        val data = graphql(collection.source, DETAIL_QUERY, variables)
        val raw = data["collection"] as? JsonObject
            ?: throw DownloadException("卡包已不可用：${collection.title}")
        val title = raw.text("title") ?: collection.title
        val artist = raw.obj("artist")
        val connection = raw["collectionItems"] as? JsonObject
        val edges = connection?.get("edges") as? JsonArray
        if (connection == null || edges == null) throw DownloadException("卡包图片列表格式已更改：$title")
        val items = LinkedHashMap<String, Item>()
        for (edge in edges) {
            val node = (edge as? JsonObject).obj("node")
            val item = node.obj("item")
            val id = item.text("id") ?: node.text("id") ?: continue
            val thumbnail = item.obj("thumbnail")
            val front = thumbnail.obj("front")
            val back = thumbnail.obj("back")
            items[id] = Item(
                id = id,
                title = item.text("title") ?: "未命名卡牌",
                uri = front.text("uri"),
                smallUri = front.text("smallUri") ?: front.text("mediumUri") ?: front.text("uri"),
                mediumUri = front.text("mediumUri") ?: front.text("uri"),
                kind = item.text("type"),
                rarity = item.obj("rarity").text("name"),
                backUri = back.text("uri"),
                backSmallUri = back.text("smallUri") ?: back.text("mediumUri") ?: back.text("uri"),
                backMediumUri = back.text("mediumUri") ?: back.text("uri"),
            )
        }
        val nextCursor = pageInfo(connection, seenCursors)
        if (nextCursor != null && edges.isEmpty()) throw DownloadException("卡包 $title 还有下一页，但当前页为空。")
        val updated = collection.copy(
            title = title,
            artistId = artist.text("id") ?: collection.artistId,
            artist = artist.text("displayName") ?: collection.artist,
            itemCount = raw.count("itemCount"),
            publishedAtMs = timestampMs(raw["startedAt"]) ?: collection.publishedAtMs,
        )
        val cover = raw.obj("thumbnail")
        return DetailPage(
            Detail(updated, raw.text("description") ?: "", cover.text("uri") ?: cover.text("mediumUri"),
                items.values.toList()),
            nextCursor,
        )
    }

    /** All pages of a collection. */
    suspend fun detail(collection: Collection): Detail {
        val items = LinkedHashMap<String, Item>()
        val seen = mutableSetOf<String>()
        var cursor: String? = null
        while (true) {
            val page = detailPage(collection, cursor, seen)
            page.detail.items.forEach { items[it.id] = it }
            cursor = page.nextCursor ?: return page.detail.copy(items = items.values.toList())
        }
    }

    /** A small public image read into memory (used to group identical card backs). */
    suspend fun previewBytes(uri: String): ByteArray {
        if (!uri.startsWith("https://")) throw DownloadException("封面链接不是 HTTPS 地址。")
        currentCoroutineContext().ensureActive()
        val request = Request.Builder().url(uri).header("Accept", "image/*").build()
        val content = try {
            client.newCall(request).await().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                val mime = response.body.contentType()?.let { "${it.type}/${it.subtype}" }?.lowercase() ?: ""
                if (!mime.startsWith("image/")) throw DownloadException("封面链接没有返回图片。")
                readAtMost(response, PREVIEW_LIMIT + 1)
            }
        } catch (e: IOException) {
            throw DownloadException("封面预览加载失败：${describe(e)}", e)
        }
        currentCoroutineContext().ensureActive()
        if (content.isEmpty() || content.size > PREVIEW_LIMIT) throw DownloadException("封面过大或为空，无法预览。")
        return content
    }

    private fun readAtMost(response: Response, limit: Int): ByteArray {
        val output = ByteArrayOutputStream()
        val buffer = ByteArray(64 * 1024)
        response.body.byteStream().use { input ->
            while (output.size() < limit) {
                val read = input.read(buffer, 0, minOf(buffer.size, limit - output.size()))
                if (read < 0) break
                output.write(buffer, 0, read)
            }
        }
        return output.toByteArray()
    }

    private fun pageInfo(connection: JsonObject, seen: MutableSet<String>): String? {
        val page = connection["pageInfo"] as? JsonObject ?: throw DownloadException("接口没有返回分页信息。")
        val hasNext = (page["hasNextPage"] as? JsonPrimitive)?.booleanOrNull ?: false
        if (!hasNext) return null
        val cursor = page.text("endCursor")
        if (cursor == null || cursor in seen) throw DownloadException("接口返回了重复或无效的分页游标，已停止以免循环。")
        seen += cursor
        return cursor
    }

    companion object {
        const val PREVIEW_LIMIT = 10_000_000
    }
}

private fun JsonObject?.obj(key: String): JsonObject? = this?.get(key) as? JsonObject

/** A non-empty text value (numbers are accepted, as Python's str() would). */
internal fun JsonObject?.text(key: String): String? {
    val value = this?.get(key) as? JsonPrimitive ?: return null
    if (value is JsonNull) return null
    return value.contentOrNull?.takeIf { it.isNotEmpty() }
}

private fun JsonObject?.count(key: String): Int {
    val value = this?.get(key) as? JsonPrimitive ?: return 0
    val number = value.longOrNull ?: value.doubleOrNull?.toLong() ?: value.contentOrNull?.toLongOrNull() ?: 0L
    return number.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt()
}

internal fun timestampMs(value: JsonElement?): Long? {
    val primitive = value as? JsonPrimitive ?: return null
    if (primitive is JsonNull || primitive.booleanOrNull != null && !primitive.isString) return null
    val number = primitive.longOrNull ?: primitive.doubleOrNull?.toLong()
        ?: primitive.contentOrNull?.trim()?.toLongOrNull() ?: return null
    return number.takeIf { it > 0 }
}
