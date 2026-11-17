package io.github.silverbullet522.diica

import io.github.silverbullet522.diica.data.Api
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.DownloadException
import io.github.silverbullet522.diica.data.Sources
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ApiTest {
    private fun variables(body: String) = Json.parseToJsonElement(body).jsonObject["variables"]!!.jsonObject

    private fun collectionsPage(id: String, next: String?) = json("""{"data": {"userCollections": {
        "edges": [{"node": {"id": "$id", "title": "Pack", "itemCount": 2,
                            "artist": {"id": "artist", "displayName": "Artist"}}}],
        "pageInfo": {"hasNextPage": ${next != null}, "endCursor": ${next?.let { "\"$it\"" } ?: "null"}}}}}""")

    @Test
    fun publicCollectionListFollowsCursorAndDeduplicates() = runBlocking {
        val pages = ArrayDeque(listOf(collectionsPage("one", "next"), collectionsPage("two", null)))
        val http = FakeHttp { pages.removeFirst() }
        val result = Api(http.client, pause = {}).listCollections(Sources.DiiCa)
        assertEquals(setOf("one", "two"), result.map { it.id }.toSet())
        assertEquals("next", variables(http.bodies[1])["pageInput"]!!.jsonObject["cursor"]!!.jsonPrimitive.content)
        assertEquals(JsonNull, variables(http.bodies[0])["artistId"])
    }

    @Test
    fun repeatedCursorStopsPagination() = runBlocking {
        val http = FakeHttp { collectionsPage("one", "same") }
        try {
            Api(http.client, pause = {}).listCollections(Sources.DiiCa)
            fail("expected an error")
        } catch (e: DownloadException) {
            assertTrue(e.message!!.contains("重复"))
        }
    }

    @Test
    fun sameArtistIsSortedByPublicDateNewestFirst() = runBlocking {
        fun node(id: String, artist: String, startedAt: String) = """{"node": {"id": "$id", "title": "$id",
            "itemCount": 1, "artist": {"id": "$artist", "displayName": "$artist"}, "startedAt": $startedAt,
            "thumbnail": {"mediumUri": "https://example.org/$id"}}}"""
        val http = FakeHttp {
            json("""{"data": {"userCollections": {"edges": [${node("old", "A", "1000")}, ${node("undated", "A", "null")},
                ${node("other", "B", "4000")}, ${node("new", "A", "3000")}],
                "pageInfo": {"hasNextPage": false, "endCursor": null}}}}""")
        }
        val result = Api(http.client, pause = {}).listCollections(Sources.DiiCa)
        assertEquals(listOf("new", "old", "undated", "other"), result.map { it.id })
        assertEquals("https://example.org/new", result[0].previewUri)
    }

    @Test
    fun retriesServerErrorsAndExplainsForbidden() = runBlocking {
        val replies = ArrayDeque(listOf(Reply(ByteArray(0), code = 503), collectionsPage("one", null)))
        val http = FakeHttp { replies.removeFirst() }
        assertEquals(1, Api(http.client, pause = {}).listCollections(Sources.DiiCa).size)
        try {
            Api(FakeHttp { Reply(ByteArray(0), code = 403) }.client, pause = {}).listCollections(Sources.DiiCa)
            fail("expected an error")
        } catch (e: DownloadException) {
            assertEquals("公开接口要求登录或访问规则已更改。", e.message)
        }
    }

    @Test
    fun publicCoverPreviewIsReadInMemory() = runBlocking {
        val api = Api(FakeHttp { Reply("jpeg bytes".toByteArray()) }.client, pause = {})
        assertEquals("jpeg bytes", api.previewBytes("https://example.org/cover").toString(Charsets.UTF_8))
        try {
            api.previewBytes("http://example.org/cover")
            fail("expected an error")
        } catch (e: DownloadException) {
            assertTrue(e.message!!.contains("HTTPS"))
        }
    }

    @Test
    fun diicaRequestsIdentifyTheApp() = runBlocking {
        // Without this header the DiiCa API serves an old 2020-2022 data set.
        val http = FakeHttp { collectionsPage("one", null) }
        val api = Api(http.client, pause = {})
        api.listCollections(Sources.DiiCa)
        api.listCollections(Sources.Liella)
        assertEquals("diica", http.requests[0].header("x-utoniq-application-key"))
        assertEquals(null, http.requests[1].header("x-utoniq-application-key"))
    }

    @Test
    fun diicaArtistsComeFromTheOfficialList() = runBlocking {
        var calls = 0
        val http = FakeHttp {
            calls += 1
            if (calls == 1) {
                json("""{"data": {"organization": {"topDisplayArtistIds": ["one", "gone", "one", "two"]}}}""")
            } else {
                json("""{"data": {
                    "a0": {"id": "one", "displayName": "One", "avatar": {"mediumUri": "https://example.org/1m", "uri": "https://example.org/1"}},
                    "a1": null,
                    "a2": {"id": "two", "displayName": "Two", "avatar": {"uri": "https://example.org/2"}}}}""")
            }
        }
        val artists = Api(http.client, pause = {}).listArtists(Sources.DiiCa)
        assertEquals(listOf("one", "two"), artists.map { it.id })
        assertEquals(listOf("One", "Two"), artists.map { it.name })
        assertEquals(listOf("https://example.org/1m", "https://example.org/2"), artists.map { it.avatarUri })
        assertEquals(2, http.requests.size)
        assertTrue(http.requests.all { it.header("x-utoniq-application-key") == "diica" })
        assertTrue("topDisplayArtistIds" in http.bodies[0])
        val lookup = variables(http.bodies[1])
        assertEquals(listOf("one", "gone", "two"), listOf("a0", "a1", "a2").map { lookup[it]!!.jsonPrimitive.content })
    }

    @Test
    fun singleArtistSourcesSkipTheOfficialList() = runBlocking {
        val http = FakeHttp { json("""{"data": {"a0": {"id": "x", "displayName": "Liella!"}}}""") }
        val artists = Api(http.client, pause = {}).listArtists(Sources.Liella)
        assertEquals(1, http.requests.size)
        assertEquals(Sources.Liella.artistId, variables(http.bodies[0])["a0"]!!.jsonPrimitive.content)
        assertEquals(listOf("Liella!"), artists.map { it.name })
    }

    @Test
    fun collectionsCanBeReadForOneArtist() = runBlocking {
        val http = FakeHttp { collectionsPage("one", null) }
        Api(http.client, pause = {}).listCollections(Sources.DiiCa, "someone")
        assertEquals("someone", variables(http.bodies[0])["artistId"]!!.jsonPrimitive.content)
    }

    private fun detailPage(id: String, cursor: String?) = json("""{"data": {"collection": {
        "id": "pack", "title": "Pack", "artist": {"id": "artist", "displayName": "Artist"},
        "description": "Description", "thumbnail": {"uri": "https://example.org/cover"}, "itemCount": 2,
        "collectionItems": {
            "edges": [{"node": {"id": "$id", "item": {"id": "$id", "title": "$id",
                "thumbnail": {"front": {"uri": "https://example.org/$id"}}}}}],
            "pageInfo": {"hasNextPage": ${cursor != null}, "endCursor": ${cursor?.let { "\"$it\"" } ?: "null"}}}}}}""")

    @Test
    fun detailCollectsAllPages() = runBlocking {
        val pages = ArrayDeque(listOf(detailPage("one", "next"), detailPage("two", null)))
        val http = FakeHttp { pages.removeFirst() }
        val pack = Collection(Sources.Liella, "pack", "Pack", "artist", "Artist", 2)
        val detail = Api(http.client, pause = {}).detail(pack)
        assertEquals(listOf("one", "two"), detail.items.map { it.id })
        assertEquals("Description", detail.description)
        assertEquals("next", variables(http.bodies[1])["pageInput"]!!.jsonObject["cursor"]!!.jsonPrimitive.content)
    }

    @Test
    fun detailPageUses24ItemsImageVariantsTypeRarityAndBack() = runBlocking {
        val http = FakeHttp {
            json("""{"data": {"collection": {"title": "Pack", "artist": {"id": "a", "displayName": "Artist"},
                "itemCount": 25, "thumbnail": {"uri": "https://example.org/cover"},
                "collectionItems": {"edges": [{"node": {"item": {"id": "one", "title": "SR001",
                    "type": "video", "rarity": {"name": "リミテッド"},
                    "thumbnail": {"front": {"smallUri": "https://example.org/small",
                                            "mediumUri": "https://example.org/medium",
                                            "uri": "https://example.org/full"},
                                  "back": {"smallUri": "https://example.org/back-s",
                                           "mediumUri": "https://example.org/back-m",
                                           "uri": "https://example.org/back"}}}}}],
                    "pageInfo": {"hasNextPage": true, "endCursor": "next"}}}}}""")
        }
        val pack = Collection(Sources.Liella, "pack", "Pack", "a", "Artist", 25)
        val api = Api(http.client, pause = {})
        val seen = mutableSetOf<String>()
        val page = api.detailPage(pack, seenCursors = seen)
        assertEquals(24, variables(http.bodies[0])["pageInput"]!!.jsonObject["limit"]!!.jsonPrimitive.content.toInt())
        assertEquals("next", page.nextCursor)
        assertEquals(setOf("next"), seen)
        val item = page.detail.items[0]
        assertEquals("https://example.org/small", item.smallUri)
        assertEquals("https://example.org/medium", item.mediumUri)
        assertEquals("video" to "リミテッド", item.kind to item.rarity)
        assertEquals(listOf("https://example.org/back-s", "https://example.org/back-m", "https://example.org/back"),
            listOf(item.backSmallUri, item.backMediumUri, item.backUri))
        try {
            api.detailPage(pack, "next", seen)
            fail("expected an error")
        } catch (e: DownloadException) {
            assertTrue(e.message!!.contains("重复"))
        }
    }
}
