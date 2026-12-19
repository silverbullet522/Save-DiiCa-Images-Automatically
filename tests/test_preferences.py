import json
import unittest
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import Mock, patch

from PIL import Image

from downloader import Artist, SOURCES
from gallery_art import preview_glow, stage_background
from gallery_preferences import Preferences
from gallery_ui import DownloaderApp, ScrollableArea, asset_path, order_artists


class PreferencesTests(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "user" / "preferences.json"

    def test_first_run_and_round_trip(self):
        self.assertEqual(Preferences.load(self.path), Preferences())
        prefs = Preferences("dark", True, {"DiiCa:b", "Liella:a"})
        prefs.save(self.path)
        self.assertEqual(Preferences.load(self.path), prefs)
        prefs.favorites.clear()
        prefs.save(self.path)
        self.assertFalse(Preferences.load(self.path).favorites)

    def test_damaged_file_and_invalid_fields(self):
        self.path.parent.mkdir()
        for text in ["{", "true", "[]", '{"theme": [], "compact": 1, "favorites": "a"}']:
            with self.subTest(text=text):
                self.path.write_text(text, encoding="utf-8")
                self.assertEqual(Preferences.load(self.path), Preferences())
        data = {"theme": "unknown", "favorites": ["a", "a", "", 1, None, {}]}
        self.path.write_text(json.dumps(data), encoding="utf-8")
        self.assertEqual(Preferences.load(self.path), Preferences(favorites={"a"}))

    def test_failed_save_keeps_previous_file(self):
        Preferences("light").save(self.path)
        with patch.object(Path, "replace", side_effect=PermissionError):
            with self.assertRaises(PermissionError):
                Preferences("dark").save(self.path)
        self.assertEqual(Preferences.load(self.path).theme, "light")
        self.assertEqual(list(self.path.parent.iterdir()), [self.path])

    @patch("gallery_preferences.system_dark")
    def test_system_changes_only_affect_automatic_theme(self, system_dark):
        prefs = Preferences()
        for dark in (True, False):
            system_dark.return_value = dark
            self.assertEqual(prefs.dark, dark)
            self.assertTrue(Preferences("dark").dark)
            self.assertFalse(Preferences("light").dark)

    def test_favorites_and_search_respect_source_and_catalog_order(self):
        app = DownloaderApp.__new__(DownloaderApp)
        app.artists = order_artists([
            Artist(SOURCES["Liella"], "a", "Liella!"),
            Artist(SOURCES["DiiCa"], "a", "LiSA"),
            Artist(SOURCES["DiiCa"], "b", "Lino"),
        ])
        app.preferences = Preferences(favorites={"DiiCa:b", "Liella:a", "DiiCa:offline"})
        app.favorites_only = True
        app.artist_query = Mock()
        app.artist_query.get.return_value = "Ｌ ｉ"
        self.assertEqual([a.key for a in app._matching_artists()], ["Liella:a", "DiiCa:b"])
        self.assertEqual(app._favorite_count(), 2)
        app.artist_query.get.return_value = "lisa"
        self.assertEqual(app._matching_artists(), [])
        app.favorites_only = False
        self.assertEqual(app._matching_artists()[0].key, "DiiCa:a")
        self.assertIn("DiiCa:offline", app.preferences.favorites)


class NavigationTests(unittest.TestCase):
    def test_switching_theme_before_layout_remembers_destination_scroll(self):
        area = ScrollableArea.__new__(ScrollableArea)
        area.canvas = Mock()
        area.canvas.canvasy.return_value = 310
        area.restore_task = None
        area.after = Mock(side_effect=["packs", "artists"])
        area.after_cancel = Mock()
        area.restore_pixels(120)
        area.restore_pixels(0)
        area.after_cancel.assert_called_once_with("packs")
        self.assertEqual(area.pixels(), 0)
        area._cancel_restore()
        self.assertEqual(area.pixels(), 310)


class NightArtworkTests(unittest.TestCase):
    def test_night_ticket_fits_narrow_window(self):
        stage = stage_background(810, 156, asset_path("collection-night.webp"), dark=True)
        self.assertEqual(stage.size, (810, 156))
        self.assertLess(max(stage.getpixel((5, 5))[:3]), 140)

    def test_preview_glow_uses_card_color_and_preserves_original(self):
        source = Image.new("RGBA", (56, 72), "red")
        before = source.tobytes()
        glow = preview_glow(source, (800, 400), "#000000")
        self.assertEqual(glow.size, (800, 400))
        self.assertGreater(glow.getpixel((400, 200))[0], glow.getpixel((0, 0))[0])
        self.assertEqual(source.tobytes(), before)
