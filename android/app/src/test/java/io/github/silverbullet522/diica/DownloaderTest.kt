package io.github.silverbullet522.diica

import io.github.silverbullet522.diica.data.Api
import io.github.silverbullet522.diica.data.Collection
import io.github.silverbullet522.diica.data.Detail
import io.github.silverbullet522.diica.data.DownloadException
import io.github.silverbullet522.diica.data.DownloadStats
import io.github.silverbullet522.diica.data.Item
import io.github.silverbullet522.diica.data.Sources
import io.github.silverbullet522.diica.download.Downloader
import io.github.silverbullet522.diica.download.FileFolder
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloaderTest {
    private val root: File = Files.createTempDirectory("diica").toFile()
    private val pack = Collection(Sources.DiiCa, "pack-id", "Pack", "a", "Artist", 3)
    private val packFolder = File(root, "Artist/Pack")
    private val backFolder = File(packFolder, "卡背")

    @After
    fun cleanUp() {
        root.deleteRecursively()
    }

    /** Full images answer with their URL; small back previews share bytes per design. */
    private fun network() = FakeHttp { request ->
        val url = request.url.toString()
        if ("/small/" in url) Reply(url.split("/").dropLast(1).last().toByteArray())
        else Reply(url.toByteArray())
    }

    private fun downloader(http: FakeHttp, detail: Detail? = null) =
        Downloader(http.client, Api(http.client, pause = {}), pause = {}, fetchDetail = { detail!! })

    private fun card(id: String, title: String, back: String, rarity: String = "スーパーレア") =
        Item(id, title, "https://example.org/$id", rarity = rarity,
            backUri = "https://example.org/back/$back/$id", backSmallUri = "https://example.org/small/$back/$id")

    private fun downloadPack(cards: List<Item>, http: FakeHttp = network()): DownloadStats = runBlocking {
        val detail = Detail(pack, "", "https://example.org/cover", cards)
        downloader(http, detail).downloadCollections(listOf(pack), FileFolder(root)) { _, _, _ -> }
    }

    private fun names(folder: File) = folder.list()?.sorted() ?: emptyList()

    @Test
    fun selectedCardsSaveOnlyCardImagesAndSkipWhenDone() = runBlocking {
        val cards = listOf(Item("card-id", "Card", "https://example.org/card"))
        val http = FakeHttp { Reply("card image".toByteArray()) }
        val stats = downloader(http).downloadSelectedItems(pack, cards, FileFolder(root), { _, _, _ -> })
        assertEquals(1, stats.saved)
        assertEquals("card image", File(packFolder, "Card.jpg").readText())
        assertEquals(listOf("Card.jpg"), names(packFolder))
        val again = FakeHttp { error("no request expected") }
        assertEquals(1, downloader(again).downloadSelectedItems(pack, cards, FileFolder(root), { _, _, _ -> }).skipped)
        assertTrue(again.requests.isEmpty())
    }

    @Test
    fun fullPackSavesCoverDescriptionAndCard() {
        val replies = ArrayDeque(listOf(Reply("cover".toByteArray()), Reply("card".toByteArray())))
        val detail = Detail(pack, "Pack introduction", "https://example.org/cover",
            listOf(Item("card-id", "Card", "https://example.org/card")))
        val stats = runBlocking {
            downloader(FakeHttp { replies.removeFirst() }, detail)
                .downloadCollections(listOf(pack), FileFolder(root)) { _, _, _ -> }
        }
        assertEquals(3, stats.saved)
        assertEquals("Pack introduction", File(packFolder, "description.txt").readText())
        assertEquals("cover", File(packFolder, "cover.jpg").readText())
        assertEquals("card", File(packFolder, "Card.jpg").readText())
    }

    @Test
    fun interruptedImageIsRetriedAtomicallyThenSkipped() = runBlocking {
        val replies = ArrayDeque(listOf(Reply("broken".toByteArray(), failOnce = true),
            Reply("complete image".toByteArray())))
        val http = FakeHttp { replies.removeFirst() }
        val folder = FileFolder(root)
        val subject = downloader(http)
        assertTrue(subject.downloadImage("https://example.org/card", folder, "Vol.2"))
        assertFalse(subject.downloadImage("https://example.org/card", folder, "Vol.2"))
        assertEquals(2, http.requests.size)
        assertEquals("complete image", File(root, "Vol.2.jpg").readText())
        assertFalse(File(root, "Vol.2.jpg.part").exists())
    }

    @Test
    fun selectedDownloadUsesPackOrderForRepeatedTitles() = runBlocking {
        val first = Item("a", "SR001", "https://example.org/a")
        val second = Item("b", "SR001", "https://example.org/b")
        downloader(network()).downloadSelectedItems(pack, listOf(second), FileFolder(root), { _, _, _ -> },
            context = listOf(first, second))
        assertEquals(listOf("SR001 (2).jpg"), names(packFolder))
    }

    @Test
    fun backsAreSavedOnceInTheirFolderAndNamedAfterPersonAndRarity() {
        val http = network()
        val stats = downloadPack(listOf(card("a", "伊達さゆり SR001【Pack】", "gold"),
            card("b", "伊達さゆり SR002【Pack】", "gold"), card("c", "【Pack】ペイトン尚未 UR001", "photo", "ウルトラレア")), http)
        assertEquals(listOf("back-ペイトン尚未 UR.jpg", "back-伊達さゆり SR.jpg", "backs.json"), names(backFolder))
        assertTrue(names(packFolder).none { it.startsWith("back") })
        assertEquals(2, http.urls().count { "/back/" in it })
        val index = Json.parseToJsonElement(File(backFolder, "backs.json").readText()).jsonObject["backs"]!!.jsonObject
        assertEquals(setOf("back-ペイトン尚未 UR.jpg", "back-伊達さゆり SR.jpg"), index.values.map { it.jsonPrimitive.content }.toSet())
        assertEquals(0, stats.failed)
    }

    @Test
    fun clashingBackNamesAreNumbered() {
        downloadPack(listOf(card("a", "SR001", "gold"), card("b", "SR002", "gold"),
            card("c", "SR003", "silver"), card("d", "SR004", "silver")))
        assertEquals(listOf("back-SR 2.jpg", "back-SR.jpg", "backs.json"), names(backFolder))
    }

    @Test
    fun rerunAndSelectedDownloadSkipSavedBacks() {
        val cards = listOf(card("a", "SR001", "gold"), card("b", "SR002", "gold"), card("c", "UR001", "photo", "ウルトラレア"))
        downloadPack(cards)
        val http = network()
        val again = downloadPack(cards, http)
        // Small back previews are always read for grouping; full backs and fronts are not.
        assertTrue(http.urls().none { "/back/" in it || it == "https://example.org/a" })
        assertEquals(0, again.saved)
        val selected = runBlocking {
            downloader(http).downloadSelectedItems(pack, listOf(cards[1]), FileFolder(root), { _, _, _ -> })
        }
        assertEquals(2, selected.skipped)
        assertEquals(listOf("back-SR.jpg", "back-UR.jpg", "backs.json"), names(backFolder))
    }

    @Test
    fun backGroupingFailureKeepsFrontsAndCreatesNoBackFolder() {
        val http = FakeHttp { request ->
            if ("/small/" in request.url.toString()) Reply(ByteArray(0), code = 500) else Reply("front".toByteArray())
        }
        val stats = runBlocking {
            downloader(http, Detail(pack, "", null, listOf(card("a", "SR001", "gold"), card("b", "R001", "grey", "レア"))))
                .downloadCollections(listOf(pack), FileFolder(root)) { _, _, _ -> }
        }
        assertTrue(File(packFolder, "SR001.jpg").isFile)
        assertFalse(backFolder.exists())
        assertEquals(2, stats.failed)  // missing cover link + back grouping
    }

    @Test
    fun writingAnExistingFileReplacesIt() {
        val folder = FileFolder(root)
        folder.write("backs.json") { it.write("one".toByteArray()) }
        folder.write("backs.json") { it.write("two".toByteArray()) }
        assertEquals("two", File(root, "backs.json").readText())
        assertEquals(listOf("backs.json"), names(root))
    }

    @Test
    fun unsupportedImageTypeFailsAfterRetries() = runBlocking {
        val http = FakeHttp { Reply("<html>".toByteArray(), "text/html") }
        try {
            downloader(http).downloadImage("https://example.org/card", FileFolder(root), "Card")
            throw AssertionError("expected an error")
        } catch (e: DownloadException) {
            assertEquals("图片服务器返回了不支持的格式：text/html", e.message)
        }
        assertEquals(3, http.requests.size)
        assertTrue(names(root).isEmpty())
    }
}
