from __future__ import annotations

import json
import sqlite3
import unittest
from concurrent.futures import ThreadPoolExecutor
from dataclasses import replace
from pathlib import Path
from tempfile import TemporaryDirectory
from unittest.mock import Mock, patch

from downloader import Collection, Item, SOURCES
from draw_log import DrawLog
from draw_pool import DrawPool
from draw_stage import DrawStage
from gallery_preferences import Preferences
from gallery_ui import DownloaderApp


class DrawLogTests(unittest.TestCase):
    def setUp(self):
        directory = TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.path = Path(directory.name) / "data" / "draws.sqlite3"
        self.store = DrawLog(self.path)
        self.pack = Collection(SOURCES["Liella"], "p", "星光 ✦", "a", "Artist", 1)
        self.key = self.pack.source.name, self.pack.id
        self.item = Item("a", "限定 A", "https://example.org/a", rarity="lr")
        self.pool = DrawPool([self.item])

    def test_empty_gallery_does_not_need_a_database(self):
        self.assertEqual(self.store.overview(), {})
        self.assertEqual(self.store.saved_packs(), ())
        self.assertFalse(self.path.exists())

    def test_reopen_restores_counts_round_order_and_first_copy(self):
        with patch("draw_log.time.time", return_value=1234567890):
            first = self.store.draw(self.pack, self.pool, 10)
            last = self.store.draw(self.pack, DrawPool([self.item]), 1)
        reopened = DrawLog(self.path)
        self.assertEqual(reopened.overview(), {self.key: (11, 1)})
        self.assertEqual(reopened.counts(self.key), {"a": 11})
        self.assertEqual(reopened.catalog(self.key), [self.item])
        self.assertEqual(reopened.saved_packs(), (self.pack,))
        size, latest = reopened.history(self.key, self.pool, 0, 1)
        self.assertEqual(size, 2)
        self.assertEqual(latest[0].timestamp, 1234567890)
        self.assertEqual(latest[0].hits, last)
        self.assertFalse(last[0].new)
        previous = reopened.history(self.key, self.pool, 1, 1)[1][0]
        self.assertEqual(previous.hits, first)
        self.assertEqual([hit.new for hit in previous.hits], [True] + [False] * 9)

    def test_different_services_or_packs_with_same_card_id(self):
        other = replace(self.pack, source=SOURCES["DiiCa"])
        third = replace(other, id="q")
        for pack in (self.pack, other, third):
            self.assertTrue(self.store.draw(pack, self.pool, 1)[0].new)
        self.assertEqual(self.store.saved_packs(), (third, other, self.pack))
        self.assertEqual(len(self.store.overview()), 3)
        self.assertEqual(self.store.counts(self.key), {"a": 1})

    def test_album_filters_in_catalog_order_never_count_removed_cards(self):
        items = [Item("n", "N", None, rarity="N"), self.item, Item("r", "R", None, rarity="R")]
        pool = DrawPool(items)
        pool.restore({"a": 3, "n": 2, "retired": 5})
        self.assertEqual([h.item.id for h in pool.album()], ["n", "a", "r"])
        self.assertEqual([h.item.id for h in pool.album("owned")], ["n", "a"])
        self.assertEqual([h.item.id for h in pool.album("missing")], ["r"])
        self.assertEqual((pool.total, len(pool.seen)), (10, 2))

    def test_names_and_rarities_at_draw_time_survive_catalog_updates(self):
        self.store.draw(self.pack, self.pool, 1)
        updated = replace(self.item, title="新名称", rarity="N")
        new_pool = DrawPool([updated])
        self.store.draw(self.pack, new_pool, 1)
        self.assertEqual(self.store.catalog(self.key), [updated])
        size, batches = self.store.history(self.key, new_pool, 0, 10)
        self.assertEqual(size, 2)
        self.assertEqual([(r.hits[0].item.title, r.hits[0].tier) for r in batches],
                         [("新名称", "n"), ("限定 A", "limited")])

    def test_fault_partway_through_ten_rolls_back_entire_round(self):
        self.store.draw(self.pack, self.pool, 1)
        with self.store._open() as db:
            db.execute("""CREATE TRIGGER simulate_full BEFORE INSERT ON cards
                          WHEN NEW.slot = 5 BEGIN SELECT RAISE(ABORT, 'no space'); END""")
        with self.assertRaises(sqlite3.Error):
            self.store.draw(self.pack, self.pool, 10)
        self.assertEqual(self.store.overview(), {self.key: (1, 1)})
        self.assertEqual(self.pool.total, 1)
        self.assertEqual(self.store.history(self.key, self.pool, 0, 10)[0], 1)

    def test_two_processes_do_not_lose_draws_or_both_mark_new(self):
        self.store.counts(self.key)
        def play(_):
            return DrawLog(self.path).draw(self.pack, DrawPool([self.item]), 10)
        with ThreadPoolExecutor(2) as workers:
            results = list(workers.map(play, range(2)))
        self.assertEqual(sum(hit.new for group in results for hit in group), 1)
        self.assertEqual(self.store.counts(self.key), {"a": 20})

    def test_old_preferences_load_and_mute_survives_restart(self):
        path = self.path.with_suffix(".json")
        path.parent.mkdir()
        path.write_text(json.dumps({"theme": "dark", "favorites": ["Liella:a"]}))
        prefs = Preferences.load(path)
        self.assertTrue(prefs.draw_sound)
        prefs.draw_sound = False
        prefs.save(path)
        self.assertEqual(Preferences.load(path), Preferences("dark", False, {"Liella:a"}, False))

    def test_timeline_keeps_all_flips_and_finishes_with_completion(self):
        stage = DrawStage.__new__(DrawStage)
        stage.hits = self.pool.draw(10)
        stage.best = stage.hits[0]
        stage.complete = True
        stage.motion = Mock()
        play = Mock()
        stage.reveal(play)
        cues = play.call_args.args[0]
        duration = stage.motion.play.call_args.args[1]
        self.assertEqual([cue.name for cue in cues],
                         ["deal", "charge", "limited"] + ["spark"] * 10 + ["complete"])
        self.assertEqual(cues[2].delay, round(duration * .44 * .38))
        self.assertEqual(cues[2].delay - cues[1].delay, 410)
        self.assertEqual(cues[-1].delay, duration)
        self.assertEqual(cues, sorted(cues))

    def test_cover_and_keyboard_open_the_selected_mode(self):
        app = DownloaderApp.__new__(DownloaderApp)
        app._open_collection = Mock()
        app._open_draw = Mock()
        app._open_pack(self.pack)
        app._open_collection.assert_called_once_with(self.pack)
        app._open_draw.assert_not_called()
        app.draw_mode = True
        app._open_pack(self.pack)
        app._open_draw.assert_called_once_with(self.pack)
        app._open_collection.assert_called_once()
