import io
import queue
import threading
import unittest
from collections import OrderedDict
from unittest.mock import Mock, patch

from PIL import Image

from app import decode_preview_image, format_public_date
from gallery_art import stage_background
from gallery_ui import (PEYTON_ID, DetailState, DownloaderApp, ImageSlot, asset_path, clamp_view,
                        colorref, compact_title, fit_zoom, item_matches, order_artists, sort_packs,
                        order_rarities, preview_uris, search_artists, slider_position, slider_zoom,
                        thumb_span, zoom_at, zoom_limits)
from downloader import Artist, Collection, Item, SOURCES


class GalleryTests(unittest.TestCase):
    def test_search_normalizes_width_case_and_whitespace_without_reordering(self):
        artists = order_artists([
            Artist(SOURCES["DiiCa"], PEYTON_ID, "ペイトン 尚未"),
            Artist(SOURCES["Liella"], "a", "Liella! Collection"),
            Artist(SOURCES["DiiCa"], "b", "LiSA"),
        ])
        self.assertEqual(search_artists(artists, " ﾍﾟｲﾄﾝ尚 "), artists[:1])
        self.assertEqual(search_artists(artists, "Ｌ　i"), artists[1:])
        self.assertEqual(search_artists(artists, "   "), artists)
        self.assertEqual(search_artists(artists, "unknown"), [])

    def test_stage_artwork_at_small_and_large_window_sizes(self):
        for size in [(814, 144), (1600, 192)]:
            stage = stage_background(*size, asset_path("collection-stage.webp"))
            self.assertEqual(stage.size, size)
            self.assertGreater(stage.getpixel((5, 5))[0], 200)


class PreviewTests(unittest.TestCase):
    def test_rotation_is_clockwise_refits_and_preserves_original(self):
        app = DownloaderApp.__new__(DownloaderApp)
        app.modal = object()
        app.preview_surface = Mock()
        app.stage = Mock()
        app._render_preview = Mock()
        original = Image.new("RGB", (3, 5))
        original.putpixel((0, 0), (255, 0, 0))
        app.preview_source = original
        app.preview_final = True
        app.preview_fit_mode = False
        app.preview_image_data = b"unchanged"
        app._rotate_preview()
        app.stage.prepare.assert_called_once_with("rotate")
        self.assertEqual(app.preview_source.size, (5, 3))
        self.assertEqual(app.preview_source.getpixel((4, 0)), (255, 0, 0))
        self.assertTrue(app.preview_fit_mode)
        for _ in range(3):
            app._rotate_preview()
        self.assertEqual(app.preview_source, original)
        self.assertEqual(app.preview_image_data, b"unchanged")

    def test_jpeg_cover_is_decoded_and_scaled(self):
        stream = io.BytesIO()
        Image.new("RGB", (1000, 600), "#276e7c").save(stream, format="JPEG")
        preview = decode_preview_image(stream.getvalue())
        self.assertLessEqual(preview.width, 278)
        self.assertLessEqual(preview.height, 290)
        self.assertEqual(preview.mode, "RGB")

    def test_missing_public_date_is_blank(self):
        self.assertEqual(format_public_date(None), "—")

    def test_artist_priority_and_pack_dates(self):
        artists = order_artists([
            Artist(SOURCES["DiiCa"], "other", "LiSA"),
            Artist(SOURCES["Liella"], SOURCES["Liella"].artist_id, "Liella! Collection"),
            Artist(SOURCES["DiiCa"], PEYTON_ID, "ペイトン尚未"),
            Artist(SOURCES["Liyuu"], SOURCES["Liyuu"].artist_id, "Liyuu"),
            Artist(SOURCES["DiiCa"], "other", "LiSA"),
        ])
        self.assertEqual([artist.name for artist in artists], ["ペイトン尚未", "LIELLA", "LIYUU", "LiSA"])

        def pack(pack_id, date):
            return Collection(SOURCES["DiiCa"], pack_id, pack_id, "other", "LiSA", 1, date)
        self.assertEqual([p.id for p in sort_packs([pack("old", 1000), pack("undated", None),
                                                    pack("new", 3000)])],
                         ["new", "old", "undated"])

    def test_circular_avatar_has_transparent_corners(self):
        stream = io.BytesIO()
        Image.new("RGB", (100, 80), "red").save(stream, format="PNG")
        avatar = decode_preview_image(stream.getvalue(), (80, 80), circle=True)
        self.assertEqual(avatar.size, (80, 80))
        self.assertEqual(avatar.getpixel((0, 0))[3], 0)
        self.assertEqual(avatar.getpixel((40, 40))[3], 255)

    def test_large_preview_scales_with_window(self):
        stream = io.BytesIO()
        Image.new("RGB", (100, 160), "#442266").save(stream, format="PNG")
        preview = decode_preview_image(stream.getvalue(), (400, 500),
                                       allow_upscale=True)
        self.assertEqual(preview.size, (312, 500))

    def test_long_grid_title_is_clamped_to_three_lines(self):
        font = Mock()
        font.measure.side_effect = lambda value: len(value) * 10
        title = compact_title("ABCDEFGHIJKLMNOPQRSTUVWXYZ", font, 50)
        lines = title.splitlines()
        self.assertEqual(len(lines), 3)
        self.assertTrue(lines[-1].endswith("…"))
        self.assertTrue(all(len(line) * 10 <= 50 for line in lines))

    def test_english_word_moves_together_to_next_line(self):
        font = Mock()
        font.measure.side_effect = lambda value: len(value) * 10
        title = compact_title("ABC Pack XYZ", font, 70)
        self.assertEqual(title.splitlines(), ["ABC", "Pack", "XYZ"])

    def test_preview_navigation_loads_next_page_at_boundary(self):
        pack = Collection(SOURCES["DiiCa"], "pack", "Pack", "artist", "Artist", 3)
        first = Item("first", "First", "https://example.org/first")
        second = Item("second", "Second", "https://example.org/second")
        state = DetailState(items=OrderedDict([(first.id, first),
                                               (second.id, second)]))
        app = DownloaderApp.__new__(DownloaderApp)
        app.modal = object()
        app.collection = pack
        app.detail_states = {pack.id: state}
        app.preview_item_id = first.id
        app.preview_next_button = Mock()
        app.preview_counter = Mock()
        app._set_preview_item = Mock(side_effect=lambda item: setattr(app, "preview_item_id", item.id))
        app._request_next_page = Mock()

        app._navigate_preview(1)
        self.assertEqual(app.preview_item_id, second.id)
        app._navigate_preview(1)
        self.assertTrue(app.preview_pending_next)
        app._request_next_page.assert_called_once()

        third = Item("third", "Third", "https://example.org/third")
        state.items[third.id] = third
        app._advance_preview_after_page()
        self.assertEqual(app.preview_item_id, third.id)

    def test_preview_resize_refits_to_the_new_window_size(self):
        app = DownloaderApp.__new__(DownloaderApp)
        app.modal = Mock()
        app.modal.winfo_width.return_value = 680
        app.preview_title = Mock()
        app.preview_item_id = "card"
        app.preview_resize_job = "pending"
        app.glow_size = (400, 500)
        app.preview_source = Image.new("RGB", (1080, 1700))
        app.preview_fit_mode = True
        app._preview_view = Mock(return_value=(620, 760))
        app._render_preview = Mock()

        app._resize_preview()

        self.assertIsNone(app.preview_resize_job)
        app._render_preview.assert_called_once_with()
        self.assertAlmostEqual(app._preview_fit_zoom(), (760 - 24) / 1700)


class CardInfoTests(unittest.TestCase):
    def setUp(self):
        self.pack = Collection(SOURCES["DiiCa"], "pack", "Pack", "artist", "Artist", 4)
        self.cards = [
            Item("n1", "N001", "https://example.org/n1", kind="wallpaper", rarity="ノーマル"),
            Item("v1", "SR001", "https://example.org/v1", kind="video", rarity="スーパーレア",
                 back_uri="https://example.org/back", back_medium_uri="https://example.org/back-m"),
            Item("n2", "N002", "https://example.org/n2", kind="wallpaper", rarity="ノーマル"),
            Item("v2", "L001", "https://example.org/v2", kind="video", rarity="リミテッド"),
        ]
        self.state = DetailState(items=OrderedDict((card.id, card) for card in self.cards))

    def preview_app(self, filters=None):
        app = DownloaderApp.__new__(DownloaderApp)
        app.modal = object()
        app.collection = self.pack
        app.detail_states = {self.pack.id: self.state}
        app.detail_filters = filters or {}
        app.preview_next_button = Mock()
        app.preview_counter = Mock()
        app._set_preview_item = Mock(side_effect=lambda item: setattr(app, "preview_item_id", item.id))
        app._request_next_page = Mock()
        return app

    def test_rarities_are_ordered_rarest_first(self):
        self.assertEqual(order_rarities(["ノーマル", "レア", None, "リミテッド", "Special", "レア"]),
                         ["リミテッド", "レア", "ノーマル", "Special"])

    def test_item_matches_type_and_rarity(self):
        video = self.cards[1]
        self.assertTrue(item_matches(video, None, None))
        self.assertTrue(item_matches(video, "video", "スーパーレア"))
        self.assertFalse(item_matches(video, "audio", None))
        self.assertFalse(item_matches(video, None, "リミテッド"))

    def test_preview_navigation_follows_filter(self):
        app = self.preview_app({self.pack.id: ("video", None)})
        app.preview_item_id = "v1"
        app._navigate_preview(1)
        self.assertEqual(app.preview_item_id, "v2")
        app._navigate_preview(-1)
        self.assertEqual(app.preview_item_id, "v1")

    def test_flip_preview_toggles_side_for_cards_with_backs(self):
        app = self.preview_app()
        app.preview_item_id = "v1"
        app.preview_side = "front"
        app.view_generation = 3
        app.image_failed = {(3, "modal:v1")}
        app.image_pending = {(3, "modal:v1")}
        app._flip_preview()
        self.assertEqual(app.preview_side, "back")
        self.assertEqual(app.image_failed, set())
        app._set_preview_item.assert_called_once_with(self.cards[1])
        app.preview_item_id = "n1"
        app._flip_preview()
        self.assertEqual(app.preview_side, "back")
        app._set_preview_item.assert_called_once()

    def test_back_side_loads_back_image(self):
        app = DownloaderApp.__new__(DownloaderApp)
        app.modal = Mock()
        app.image_slots = {}
        app.preview_item_id = None
        app.preview_quality_job = None
        app.preview_direction = 1
        app.stage = Mock()
        app.view_generation = 0
        app.image_failed = set()
        app.preview_side = "back"
        for name in ("preview_title", "preview_surface", "_preview_tags", "preview_flip_button"):
            setattr(app, name, Mock())
        app.image_cache = {"https://example.org/back-m": b"cached back"}
        app._preview_begin = Mock()
        app._register_image = Mock()
        app._update_preview_controls = Mock()
        app._schedule_preview_resize = Mock()
        app._set_preview_item(self.cards[1])
        # The full-size back loads; the cached medium one shows meanwhile.
        self.assertEqual(app._register_image.call_args.args[3], "https://example.org/back")
        app._preview_begin.assert_called_with(b"cached back")
        app._preview_tags.assert_called_with(self.cards[1], True)
        app._set_preview_item(self.cards[0])
        self.assertEqual(app._register_image.call_args.args[3], "https://example.org/n1")
        app.stage.prepare.assert_called_once_with("next", reverse=False)

    @patch("gallery_ui.label")
    def test_back_preview_shows_rarity_and_media_type(self, label):
        app = DownloaderApp.__new__(DownloaderApp)
        app.preview_tags = Mock()
        app.preview_tags.winfo_children.return_value = []
        app._chip = Mock()
        app._preview_tags(self.cards[1], True)
        self.assertEqual(app._chip.call_args.args[1], "スーパーレア")
        self.assertEqual(label.call_args.args[1], "视频  ·  背面")


class PagingTests(unittest.TestCase):
    def test_page_request_survives_a_stale_detail_tail(self):
        # A re-render can fire the scroll check while the old tail widget is already destroyed.
        pack = Collection(SOURCES["DiiCa"], "pack", "Pack", "artist", "Artist", 48)
        app = DownloaderApp.__new__(DownloaderApp)
        app.view = "detail"
        app.collection = pack
        app.detail_states = {pack.id: DetailState()}
        app.detail_tail = Mock()
        app.detail_tail.winfo_exists.return_value = False
        app.detail_request_counter = 0
        app.detail_cancel = threading.Event()
        app.events = queue.Queue()
        with patch("gallery_ui.get_detail_page", return_value="page"):
            app._request_next_page()
            event = app.events.get(timeout=5)
        self.assertEqual(event[0], "detail_page")
        self.assertTrue(app.detail_states[pack.id].loading)
        app.detail_tail.winfo_children.assert_not_called()


class ChromeTests(unittest.TestCase):
    def test_colorref_is_bgr(self):
        self.assertEqual(colorref("#20343f"), 0x003F3420)
        self.assertEqual(colorref("#ffffff"), 0x00FFFFFF)

    def test_thumb_span(self):
        self.assertIsNone(thumb_span(0.0, 1.0, 500, 36))
        self.assertEqual(thumb_span(0.0, 0.5, 500, 36), (0, 250))
        self.assertEqual(thumb_span(0.5, 1.0, 500, 36), (250, 500))
        # A tiny visible fraction still gets a grabbable thumb that reaches both ends.
        self.assertEqual(thumb_span(0.0, 0.01, 500, 36), (0, 36))
        self.assertEqual(thumb_span(0.99, 1.0, 500, 36), (464, 500))

    def test_breadcrumb_goes_up_the_right_number_of_levels(self):
        app = DownloaderApp.__new__(DownloaderApp)
        app.breadcrumb_parts = ["艺人", "伊達さゆり", "Pack"]
        app._back = Mock()
        app._open_crumb(0)
        self.assertEqual(app._back.call_count, 2)
        app._back.reset_mock()
        app._open_crumb(1)
        self.assertEqual(app._back.call_count, 1)


class ZoomTests(unittest.TestCase):
    def test_fit_and_limits(self):
        self.assertAlmostEqual(fit_zoom((1080, 1700), (600, 850)), 0.5)
        self.assertEqual(zoom_limits(0.5), (0.25, 4.0))
        self.assertEqual(zoom_limits(3.0), (0.5, 6.0))

    def test_image_is_centred_when_it_fits_and_kept_covering_when_larger(self):
        self.assertEqual(clamp_view((-999, 999), (400, 300), (600, 500)), (100, 100))
        self.assertEqual(clamp_view((50, -2000), (1000, 1200), (600, 500)), (0, -700))
        self.assertEqual(clamp_view((-200, -300), (1000, 1200), (600, 500)), (-200, -300))

    def test_zoom_keeps_the_point_under_the_pointer(self):
        offset = zoom_at((100, 50), 0.5, 1.0, (300, 250))
        # The image pixel under the pointer, (300-100)/0.5 = 400, is still under it.
        self.assertEqual(((300 - offset[0]) / 1.0, (250 - offset[1]) / 1.0), (400, 400))

    def test_slider_is_logarithmic_and_round_trips(self):
        self.assertEqual(slider_position(0.25, 0.25, 4.0), 0.0)
        self.assertEqual(slider_position(4.0, 0.25, 4.0), 1.0)
        self.assertAlmostEqual(slider_position(1.0, 0.25, 4.0), 0.5)
        self.assertAlmostEqual(slider_zoom(slider_position(1.7, 0.25, 4.0), 0.25, 4.0), 1.7)

    def test_preview_loads_full_size_with_smaller_fallbacks(self):
        card = Item("c", "SR001", "https://e/full", "https://e/small", "https://e/medium",
                    back_uri="https://e/back", back_medium_uri="https://e/back-m")
        self.assertEqual(preview_uris(card, False), ("https://e/full", ["https://e/medium", "https://e/small"]))
        self.assertEqual(preview_uris(card, True), ("https://e/back", ["https://e/back-m"]))
        medium_only = Item("m", "N001", None, medium_uri="https://e/medium")
        self.assertEqual(preview_uris(medium_only, False), ("https://e/medium", []))


if __name__ == "__main__":
    unittest.main()
