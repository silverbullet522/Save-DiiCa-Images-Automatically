import io
import json
import tempfile
import threading
import unittest
from email.message import Message
from pathlib import Path
from unittest.mock import patch

from datetime import datetime

from downloader import (
    SOURCES,
    Collection,
    card_file_names,
    collection_folder,
    Detail,
    DownloadError,
    _download_image,
    _graphql,
    download_collections,
    download_selected_items,
    get_detail_page,
    get_preview_bytes,
    get_detail,
    list_artists,
    list_collections,
    safe_name,
    Item,
)


class FakeResponse:
    def __init__(self, content: bytes, content_type: str = "image/jpeg", fail_once=False):
        self._stream = io.BytesIO(content)
        self._fail_once = fail_once
        self.headers = Message()
        self.headers["Content-Type"] = content_type
        self.headers["Content-Length"] = str(len(content))

    def __enter__(self):
        return self

    def __exit__(self, *_args):
        return False

    def read(self, size):
        if self._fail_once:
            self._fail_once = False
            raise OSError("connection interrupted")
        return self._stream.read(size)


class DownloaderTests(unittest.TestCase):
    def setUp(self):
        self.cancel = threading.Event()

    def test_diica_requests_identify_the_app(self):
        # Without this header the DiiCa API serves an old 2020-2022 data set.
        sent = []

        class Reply(io.BytesIO):
            def __enter__(self):
                return self

            def __exit__(self, *_args):
                return False

        def urlopen(request, timeout=None):
            sent.append(request)
            return Reply(b'{"data": {}}')

        with patch("downloader.urllib.request.urlopen", side_effect=urlopen):
            _graphql(SOURCES["DiiCa"], "query { x }", {}, self.cancel)
            _graphql(SOURCES["Liella"], "query { x }", {}, self.cancel)
        self.assertEqual(sent[0].get_header("X-utoniq-application-key"), "diica")
        self.assertIsNone(sent[1].get_header("X-utoniq-application-key"))

    def test_public_collection_list_follows_cursor_and_deduplicates(self):
        def page(collection_id, next_cursor):
            return {"userCollections": {
                "edges": [{"node": {
                    "id": collection_id, "title": "Pack", "itemCount": 2,
                    "artist": {"id": "artist", "displayName": "Artist"},
                }}],
                "pageInfo": {"hasNextPage": bool(next_cursor), "endCursor": next_cursor},
            }}

        with patch("downloader._graphql", side_effect=[page("one", "next"), page("two", None)]) as request:
            result = list_collections(SOURCES["DiiCa"], self.cancel)
        self.assertEqual({pack.id for pack in result}, {"one", "two"})
        self.assertEqual(request.call_args_list[1].args[2]["pageInput"]["cursor"], "next")
        self.assertIsNone(request.call_args_list[0].args[2]["artistId"])

    def test_diica_artists_come_from_the_official_list(self):
        responses = [
            {"organization": {"topDisplayArtistIds": ["a", "gone", "b", "a"]}},
            {"a0": {"id": "a", "displayName": "伊波杏樹", "avatar": {"mediumUri": "https://example.org/a"}},
             "a1": None,  # a removed artist
             "a2": {"id": "b", "displayName": "LiSA", "avatar": None}},
        ]
        with patch("downloader._graphql", side_effect=responses) as request:
            artists = list_artists(SOURCES["DiiCa"], self.cancel)
        self.assertEqual([(a.id, a.name, a.avatar_uri) for a in artists],
                         [("a", "伊波杏樹", "https://example.org/a"), ("b", "LiSA", None)])
        self.assertIn("topDisplayArtistIds", request.call_args_list[0].args[1])
        self.assertEqual(request.call_args_list[1].args[2], {"a0": "a", "a1": "gone", "a2": "b"})

    def test_single_artist_sources_skip_the_official_list(self):
        reply = {"a0": {"id": SOURCES["Liyuu"].artist_id, "displayName": "Liyuu"}}
        with patch("downloader._graphql", return_value=reply) as request:
            artists = list_artists(SOURCES["Liyuu"], self.cancel)
        self.assertEqual([a.name for a in artists], ["Liyuu"])
        self.assertEqual(request.call_count, 1)

    def test_collections_can_be_read_for_one_artist(self):
        empty = {"userCollections": {"edges": [], "pageInfo": {"hasNextPage": False, "endCursor": None}}}
        with patch("downloader._graphql", return_value=empty) as request:
            list_collections(SOURCES["DiiCa"], self.cancel, artist_id="artist-x")
        self.assertEqual(request.call_args.args[2]["artistId"], "artist-x")

    def test_repeated_cursor_stops_pagination(self):
        data = {"userCollections": {
            "edges": [{"node": {"id": "one", "artist": {"id": "a"}}}],
            "pageInfo": {"hasNextPage": True, "endCursor": "same"},
        }}
        with patch("downloader._graphql", return_value=data):
            with self.assertRaisesRegex(DownloadError, "重复"):
                list_collections(SOURCES["DiiCa"], self.cancel)

    def test_same_artist_is_sorted_by_public_date_newest_first(self):
        def node(collection_id, artist, started_at):
            return {"node": {
                "id": collection_id, "title": collection_id, "itemCount": 1,
                "artist": {"id": artist, "displayName": artist},
                "startedAt": started_at,
                "thumbnail": {"mediumUri": f"https://example.org/{collection_id}"},
            }}

        data = {"userCollections": {
            "edges": [node("old", "A", 1000), node("undated", "A", None),
                      node("other", "B", 4000), node("new", "A", 3000)],
            "pageInfo": {"hasNextPage": False, "endCursor": None},
        }}
        with patch("downloader._graphql", return_value=data):
            result = list_collections(SOURCES["DiiCa"], self.cancel)
        self.assertEqual([pack.id for pack in result], ["new", "old", "undated", "other"])
        self.assertEqual(result[0].preview_uri, "https://example.org/new")

    def test_public_cover_preview_is_read_in_memory(self):
        with patch("downloader.urllib.request.urlopen", return_value=FakeResponse(b"jpeg bytes")):
            self.assertEqual(get_preview_bytes("https://example.org/cover", self.cancel), b"jpeg bytes")
        with self.assertRaisesRegex(DownloadError, "HTTPS"):
            get_preview_bytes("http://example.org/cover", self.cancel)

    def test_detail_collects_all_pages(self):
        collection = Collection(SOURCES["Liella"], "pack", "Pack", "artist", "Artist", 2)

        def page(item_id, cursor):
            return {"collection": {
                "id": "pack", "title": "Pack", "artist": {"id": "artist", "displayName": "Artist"},
                "description": "Description", "thumbnail": {"uri": "https://example.org/cover"},
                "itemCount": 2,
                "collectionItems": {
                    "edges": [{"node": {"id": item_id, "item": {
                        "id": item_id, "title": item_id,
                        "thumbnail": {"front": {"uri": f"https://example.org/{item_id}"}},
                    }}}],
                    "pageInfo": {"hasNextPage": bool(cursor), "endCursor": cursor},
                },
            }}

        with patch("downloader._graphql", side_effect=[page("one", "next"), page("two", None)]) as request:
            detail = get_detail(collection, self.cancel)
        self.assertEqual([item.id for item in detail.items], ["one", "two"])
        self.assertEqual(detail.description, "Description")
        self.assertEqual(request.call_args_list[1].args[2]["pageInput"]["cursor"], "next")

    def test_detail_page_uses_24_items_and_image_variants(self):
        pack = Collection(SOURCES["Liella"], "pack", "Pack", "a", "Artist", 25)
        data = {"collection": {
            "title": "Pack", "artist": {"id": "a", "displayName": "Artist"},
            "itemCount": 25, "thumbnail": {"uri": "https://example.org/cover"},
            "collectionItems": {
                "edges": [{"node": {"item": {"id": "one", "title": "One",
                    "thumbnail": {"front": {"smallUri": "https://example.org/small",
                                             "mediumUri": "https://example.org/medium",
                                             "uri": "https://example.org/full"}}}}}],
                "pageInfo": {"hasNextPage": True, "endCursor": "next"},
            },
        }}
        seen = set()
        with patch("downloader._graphql", return_value=data) as request:
            page = get_detail_page(pack, self.cancel, seen_cursors=seen)
        self.assertEqual(request.call_args.args[2]["pageInput"]["limit"], 24)
        self.assertEqual(page.next_cursor, "next")
        self.assertEqual(seen, {"next"})
        self.assertEqual(page.detail.items[0].small_uri, "https://example.org/small")
        self.assertEqual(page.detail.items[0].medium_uri, "https://example.org/medium")
        with patch("downloader._graphql", return_value=data):
            with self.assertRaisesRegex(DownloadError, "重复"):
                get_detail_page(pack, self.cancel, "next", seen)

    def test_selected_cards_save_only_card_images(self):
        pack = Collection(SOURCES["DiiCa"], "pack-id", "Pack", "a", "Artist", 2)
        cards = [Item("card-id", "Card", "https://example.org/card")]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch("downloader.urllib.request.urlopen", return_value=FakeResponse(b"card image")):
                stats = download_selected_items(pack, cards, root, self.cancel,
                                                lambda *_args: None)
            folder = root / "Artist" / "Pack"
            self.assertEqual(stats.saved, 1)
            self.assertEqual((folder / "Card.jpg").read_bytes(), b"card image")
            self.assertFalse((folder / "cover.jpg").exists())
            self.assertFalse((folder / "description.txt").exists())
            with patch("downloader.urllib.request.urlopen") as request:
                again = download_selected_items(pack, cards, root, self.cancel,
                                                lambda *_args: None)
            self.assertEqual(again.skipped, 1)
            request.assert_not_called()

    def test_full_pack_saves_cover_description_and_card(self):
        pack = Collection(SOURCES["DiiCa"], "pack-id", "Pack", "a", "Artist", 1)
        detail = Detail(pack, "Pack introduction", "https://example.org/cover",
                        (Item("card-id", "Card", "https://example.org/card"),))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch("downloader.get_detail", return_value=detail), patch(
                "downloader.urllib.request.urlopen",
                side_effect=[FakeResponse(b"cover"), FakeResponse(b"card")],
            ):
                stats = download_collections([pack], root, self.cancel,
                                             lambda *_args: None)
            folder = root / "Artist" / "Pack"
            self.assertEqual(stats.saved, 3)
            self.assertEqual((folder / "description.txt").read_text(encoding="utf-8"),
                             "Pack introduction")
            self.assertEqual((folder / "cover.jpg").read_bytes(), b"cover")
            self.assertEqual((folder / "Card.jpg").read_bytes(), b"card")

    def test_jpeg_retry_uses_atomic_file_and_then_skips(self):
        with tempfile.TemporaryDirectory() as directory:
            base = Path(directory) / "Vol.2 [card-id]"
            responses = [FakeResponse(b"broken", fail_once=True), FakeResponse(b"complete image")]
            with patch("downloader.urllib.request.urlopen", side_effect=responses) as request:
                with patch("downloader._retry_pause"):
                    self.assertTrue(_download_image("https://example.org/card", base, self.cancel))
                self.assertFalse(_download_image("https://example.org/card", base, self.cancel))
            self.assertEqual(request.call_count, 2)
            self.assertEqual((Path(directory) / "Vol.2 [card-id].jpg").read_bytes(), b"complete image")
            self.assertFalse((Path(directory) / "Vol.2 [card-id].jpg.part").exists())

    def test_windows_names_are_safe(self):
        self.assertEqual(safe_name('CON'), '_CON')
        self.assertEqual(safe_name('Live: 2026 / Pack?.'), 'Live_ 2026 _ Pack_')


def card(item_id, title, back, rarity="スーパーレア"):
    """A card whose back preview/full image URIs are keyed by the back design name."""
    return Item(item_id, title, f"https://example.org/{item_id}", rarity=rarity,
                back_uri=f"https://example.org/back/{back}/{item_id}",
                back_small_uri=f"https://example.org/small/{back}/{item_id}")


def fake_network(urls):
    """Record full-image requests; small back previews share bytes per design."""
    def preview(uri, _cancel):
        return uri.split("/")[-2].encode()
    def urlopen(request, timeout=None):
        urls.append(request.full_url)
        return FakeResponse(request.full_url.encode())
    return (patch("downloader.get_preview_bytes", side_effect=preview),
            patch("downloader.urllib.request.urlopen", side_effect=urlopen))


class CardBackTests(unittest.TestCase):
    def setUp(self):
        self.cancel = threading.Event()
        self.pack = Collection(SOURCES["DiiCa"], "pack-id", "Pack", "a", "Artist", 3)
        self.folder_parts = ("Artist", "Pack")
        self.back_parts = self.folder_parts + ("卡背",)

    def download_pack(self, root, cards, urls):
        detail = Detail(self.pack, "", "https://example.org/cover", tuple(cards))
        preview, urlopen = fake_network(urls)
        with patch("downloader.get_detail", return_value=detail), preview, urlopen:
            return download_collections([self.pack], root, self.cancel, lambda *_args: None)

    def download_selected(self, root, cards, urls):
        preview, urlopen = fake_network(urls)
        with preview, urlopen:
            return download_selected_items(self.pack, cards, root, self.cancel,
                                           lambda *_args: None)

    def back_names(self, cards):
        with tempfile.TemporaryDirectory() as directory:
            self.download_pack(Path(directory), cards, [])
            folder = Path(directory).joinpath(*self.back_parts)
            return sorted(p.stem for p in folder.glob("back-*"))

    def test_detail_page_reads_type_rarity_and_back(self):
        data = {"collection": {
            "title": "Pack", "artist": {"id": "a", "displayName": "Artist"}, "itemCount": 1,
            "collectionItems": {
                "edges": [{"node": {"item": {
                    "id": "one", "title": "SR001", "type": "video", "rarity": {"name": "リミテッド"},
                    "thumbnail": {"front": {"uri": "https://example.org/front"},
                                  "back": {"smallUri": "https://example.org/back-s",
                                           "mediumUri": "https://example.org/back-m",
                                           "uri": "https://example.org/back"}}}}}],
                "pageInfo": {"hasNextPage": False, "endCursor": None},
            },
        }}
        with patch("downloader._graphql", return_value=data):
            item = get_detail_page(self.pack, self.cancel).detail.items[0]
        self.assertEqual((item.kind, item.rarity), ("video", "リミテッド"))
        self.assertEqual((item.back_small_uri, item.back_medium_uri, item.back_uri),
                         ("https://example.org/back-s", "https://example.org/back-m",
                          "https://example.org/back"))

    def test_backs_are_saved_once_and_named_after_person_and_rarity(self):
        cards = [card("a", "伊達さゆり SR001【Pack】", "gold"),
                 card("b", "伊達さゆり SR002【Pack】", "gold"),
                 card("c", "【Pack】ペイトン尚未 UR001", "photo", "ウルトラレア")]
        with tempfile.TemporaryDirectory() as directory:
            urls = []
            stats = self.download_pack(Path(directory), cards, urls)
            folder = Path(directory).joinpath(*self.back_parts)
            self.assertEqual(list(folder.parent.glob("*back*")), [])
            self.assertEqual(sorted(p.name for p in folder.glob("back-*")),
                             ["back-ペイトン尚未 UR.jpg", "back-伊達さゆり SR.jpg"])
            self.assertEqual(len([u for u in urls if "/back/" in u]), 2)
            index = json.loads((folder / "backs.json").read_text(encoding="utf-8"))["backs"]
            self.assertEqual(sorted(index.values()), ["back-ペイトン尚未 UR.jpg", "back-伊達さゆり SR.jpg"])
            self.assertEqual(stats.failed, 0)

    def test_back_without_person_or_shared_by_people_uses_the_code(self):
        self.assertEqual(self.back_names([card("a", "UR001", "u", "ウルトラレア"),
                                          card("b", "結那 N001【P】", "n", "ノーマル"),
                                          card("c", "伊達さゆり N002【P】", "n", "ノーマル"),
                                          card("d", "Liyuu R001", "r", "レア"),
                                          card("e", "Liyuu R002", "r", "レア")]),
                         ["back-Liyuu R", "back-N", "back-UR"])

    def test_clashing_labels_keep_card_number_or_are_numbered(self):
        self.assertEqual(self.back_names([card("a", "伊達さゆり UR001", "one"),
                                          card("b", "伊達さゆり UR002", "two"),
                                          card("c", "SR001", "gold"), card("d", "SR002", "gold"),
                                          card("e", "SR003", "silver"), card("f", "SR004", "silver")]),
                         ["back-SR", "back-SR 2", "back-伊達さゆり UR001", "back-伊達さゆり UR002"])

    def test_titles_without_code_use_the_card_title(self):
        self.assertEqual(self.back_names([card("a", "【4_17(金)限定】『日本武道館』限定カード", "a"),
                                          card("b", "【5_20(水)限定】『日本ガイシホール』限定カード", "b")]),
                         ["back-【4_17(金)限定】『日本武道館』限定カード",
                          "back-【5_20(水)限定】『日本ガイシホール』限定カード"])

    def test_rerun_and_selected_download_skip_saved_backs(self):
        cards = [card("a", "SR001", "gold"), card("b", "SR002", "gold"),
                 card("c", "UR001", "photo", "ウルトラレア")]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.download_pack(root, cards, [])
            urls = []
            again = self.download_pack(root, cards, urls)
            self.assertEqual(urls, [])
            self.assertEqual(again.saved, 0)
            selected = self.download_selected(root, [cards[1]], urls)
            self.assertEqual(urls, [])
            self.assertEqual(selected.skipped, 2)
            folder = root.joinpath(*self.back_parts)
            self.assertEqual(sorted(p.stem for p in folder.glob("back-*")), ["back-SR", "back-UR"])

    def test_backs_in_pack_folder_are_moved_and_renamed_without_download(self):
        cards = [card("a", "SR001", "gold"), card("b", "SR002", "gold"),
                 card("c", "Liyuu UR001", "photo", "ウルトラレア")]
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            self.download_pack(root, cards, [])
            pack, folder = root.joinpath(*self.folder_parts), root.joinpath(*self.back_parts)
            # Recreate an earlier layout: backs and backs.json in the pack folder, old names.
            index = json.loads((folder / "backs.json").read_text(encoding="utf-8"))
            old = {"back-SR.jpg": "back - スーパーレア.jpg",
                   "back-Liyuu UR.jpg": "Liyuu UR001 [c] back.jpg"}
            for new_name, old_name in old.items():
                (folder / new_name).rename(pack / old_name)
            index["backs"] = {key: old[name] for key, name in index["backs"].items()}
            (pack / "backs.json").write_text(json.dumps(index), encoding="utf-8")
            (folder / "backs.json").unlink()
            folder.rmdir()
            urls = []
            stats = self.download_pack(root, cards, urls)
            self.assertEqual(urls, [])
            self.assertEqual(stats.saved, 0)
            self.assertEqual(list(pack.glob("*back*")), [])
            self.assertEqual(sorted(p.name for p in folder.iterdir()),
                             ["back-Liyuu UR.jpg", "back-SR.jpg", "backs.json"])
            index = json.loads((folder / "backs.json").read_text(encoding="utf-8"))["backs"]
            self.assertEqual(sorted(index.values()), ["back-Liyuu UR.jpg", "back-SR.jpg"])

    def test_back_grouping_failure_keeps_fronts_and_skips_backs(self):
        cards = [card("a", "SR001", "gold"), card("b", "R001", "grey", "レア")]
        detail = Detail(self.pack, "", None, tuple(cards))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch("downloader.get_detail", return_value=detail), patch(
                    "downloader.get_preview_bytes", side_effect=DownloadError("offline")), patch(
                    "downloader.urllib.request.urlopen",
                    side_effect=lambda request, timeout=None: FakeResponse(b"front")):
                stats = download_collections([self.pack], root, self.cancel, lambda *_args: None)
            folder = root.joinpath(*self.folder_parts)
            self.assertTrue((folder / "SR001.jpg").is_file())
            self.assertEqual(list(folder.glob("*back*")), [])
            self.assertFalse((folder / "卡背").exists())
            self.assertEqual(stats.failed, 2)  # missing cover link + back grouping

class FileNameTests(unittest.TestCase):
    def setUp(self):
        self.cancel = threading.Event()

    def test_pack_folder_is_public_date_and_title(self):
        published = int(datetime(2025, 1, 1, 12, 0).timestamp() * 1000)
        pack = Collection(SOURCES["DiiCa"], "pack-id", "ペイトン尚未バースデーパーティー2024「ミラクル」Pack",
                          "a", "ペイトン尚未", 1, published)
        self.assertEqual(collection_folder(Path("root"), pack),
                         Path("root") / "ペイトン尚未" / "[250101]ペイトン尚未バースデーパーティー2024「ミラクル」Pack")
        undated = Collection(SOURCES["DiiCa"], "pack-id", "Pack", "a", "Artist", 1)
        self.assertEqual(collection_folder(Path("root"), undated), Path("root") / "Artist" / "Pack")

    def test_repeated_card_titles_are_numbered_in_pack_order(self):
        cards = [Item("a", "SR001", None), Item("b", "N001", None), Item("c", "SR001", None),
                 Item("d", "sr001", None)]
        self.assertEqual(card_file_names(cards),
                         {"a": "SR001", "b": "N001", "c": "SR001 (2)", "d": "sr001 (3)"})

    def test_selected_download_uses_pack_order_for_repeated_titles(self):
        pack = Collection(SOURCES["DiiCa"], "pack-id", "Pack", "a", "Artist", 2)
        first, second = Item("a", "SR001", "https://example.org/a"), Item("b", "SR001", "https://example.org/b")
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch("downloader.urllib.request.urlopen", return_value=FakeResponse(b"b")):
                download_selected_items(pack, [second], root, self.cancel, lambda *_args: None,
                                        context=[first, second])
            self.assertTrue((root / "Artist" / "Pack" / "SR001 (2).jpg").is_file())
            self.assertFalse((root / "Artist" / "Pack" / "SR001.jpg").exists())

    def test_folders_and_cards_from_earlier_versions_are_renamed_not_refetched(self):
        published = int(datetime(2025, 1, 1, 12, 0).timestamp() * 1000)
        pack = Collection(SOURCES["DiiCa"], "pack-id", "Pack", "a", "Artist", 1, published)
        detail = Detail(pack, "Intro", "https://example.org/cover",
                        (Item("card-id", "Card", "https://example.org/card"),))
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            old = root / "Artist" / "Pack [pack-id]"
            old.mkdir(parents=True)
            (old / "Card [card-id].jpg").write_bytes(b"old card")
            (old / "cover.jpg").write_bytes(b"old cover")
            (old / "description.txt").write_text("Intro", encoding="utf-8")
            with patch("downloader.get_detail", return_value=detail), patch(
                    "downloader.urllib.request.urlopen") as request:
                stats = download_collections([pack], root, self.cancel, lambda *_args: None)
            request.assert_not_called()
            folder = root / "Artist" / "[250101]Pack"
            self.assertFalse(old.exists())
            self.assertEqual(sorted(p.name for p in folder.iterdir()),
                             ["Card.jpg", "cover.jpg", "description.txt"])
            self.assertEqual((folder / "Card.jpg").read_bytes(), b"old card")
            self.assertEqual((stats.saved, stats.failed), (0, 0))


if __name__ == "__main__":
    unittest.main()
