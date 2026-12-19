from collections import Counter
from unittest import TestCase
from unittest.mock import Mock

from PIL import Image

from downloader import Item
from draw_art import card_back, star_stage
from draw_pool import DrawPool, WEIGHTS
from draw_stage import frame_photo
from gallery_ui import DownloaderApp


def card(key, rarity):
    return Item(key, key, None, rarity=rarity)


def picker(*choices):
    sequence = iter(choices)
    def pick(limit):
        value = next(sequence)
        assert 0 <= value < limit, (value, limit)
        return value
    return pick


class PoolTests(TestCase):
    def test_whole_partition_and_boundaries(self):
        pool = DrawPool([card(name, name) for name in ("LR", "UR", "SR", "R", "N")])
        tiers = [pool.draw(1, picker(ticket, 0))[0].tier for ticket in range(100)]
        self.assertEqual(Counter(tiers), {"limited": 1, "ur": 3, "sr": 12, "r": 29, "n": 55})
        self.assertEqual([tiers[i] for i in (0, 1, 4, 16, 45)], list(WEIGHTS))

    def test_renormalizes_only_present_tiers(self):
        pool = DrawPool([card("one", "UR"), card("two", "N")])
        self.assertAlmostEqual(pool.percentage("ur"), 300 / 58)
        self.assertEqual(pool.percentage("r"), 0)
        self.assertEqual(pool.draw(1, picker(2, 0))[0].item.id, "one")
        self.assertEqual(pool.draw(1, picker(3, 0))[0].item.id, "two")
        self.assertAlmostEqual(sum(map(pool.percentage, WEIGHTS)), 100)

    def test_group_size_does_not_increase_tier_weight(self):
        cards = [card(str(i), "SR") for i in range(40)]
        pool = DrawPool(cards + [card("ordinary", "Normal")])
        self.assertEqual(pool.weight, 67)
        for i, expected in enumerate(cards):
            self.assertEqual(pool.draw(1, picker(11, i))[0].item, expected)
        self.assertEqual(pool.draw(1, picker(12, 0))[0].tier, "n")

    def test_deduplicates_and_uses_latest_metadata(self):
        pool = DrawPool([card("one", "SR"), card("one", "UR"), card("two", "UR")])
        self.assertEqual(pool.size, 2)
        self.assertEqual(pool.percentage("ur"), 100.)
        self.assertEqual(pool.draw(1, picker(0, 0))[0].item.rarity, "UR")

    def test_rarity_labels_normalize_and_unrecognized_stays_drawable(self):
        table = {
            "limited": ["リミテッド", "Limited", "lr", "L", "Lim"],
            "ur": ["ウルトラレア", "Ultra Rare", " ＵＲ "],
            "sr": ["スーパーレア", "Super Rare", "SR", "SSR"],
            "r": ["レア", "Rare", "R"],
            "n": ["ノーマル", "normal", "N", None, "", "special"],
        }
        for tier, names in table.items():
            for name in names:
                with self.subTest(name=name):
                    pool = DrawPool([card("UR001", name)])
                    self.assertEqual(pool.percentage(tier), 100)

    def test_replacement_independent_ten_new_mark_only_once(self):
        pool = DrawPool([card("r", "R"), card("ur", "UR")])
        hits = pool.draw(10, picker(*([31, 0] * 10)))
        self.assertEqual([h.tier for h in hits], ["r"] * 10)
        self.assertEqual([h.new for h in hits], [True] + [False] * 9)
        self.assertFalse(pool.draw(1, picker(3, 0))[0].new)
        self.assertEqual((pool.total, len(pool.seen)), (11, 1))

    def test_invalid_count_and_empty_pack(self):
        with self.assertRaises(ValueError):
            DrawPool([])
        pool = DrawPool([card("one", "R")])
        for count in (0, 2, -1):
            with self.assertRaises(ValueError):
                pool.draw(count)
        self.assertEqual((pool.total, len(pool.seen)), (0, 0))


class GalleryDrawTests(TestCase):
    def test_duplicates_keep_separate_positions_in_draw_preview(self):
        app = DownloaderApp.__new__(DownloaderApp)
        app.modal, app.draw_window = Mock(), Mock()
        app.draw_window.cursor = 0
        app.draw_window.hits = DrawPool([card("a", "N")]).draw(10)
        app._set_preview_item = Mock()
        app._navigate_preview(-1)
        app._set_preview_item.assert_not_called()
        app._navigate_preview(1)
        self.assertEqual(app.draw_window.cursor, 1)
        app._set_preview_item.assert_called_once_with(card("a", "N"), paging=True)

    def test_artwork_is_distinct_and_scalable(self):
        for size in ((73, 116), (150, 236)):
            backs = [card_back(*size, tier) for tier in ("sealed", *WEIGHTS)]
            self.assertEqual(len({im.tobytes() for im in backs}), 6)
            for back in backs:
                self.assertEqual(back.mode, "RGBA")
                self.assertEqual(back.size, size)
                # Tiny Lanczos ringing at a transparent edge is expected.
                self.assertLessEqual(back.getpixel((0, 0))[3], 5)
        self.assertEqual(star_stage(540, 370).size, (540, 370))

    def test_draw_frame_does_not_modify_card(self):
        source = Image.new("RGB", (40, 30), "#112233")
        before = source.copy()
        result = frame_photo(source, (90, 146), "limited")
        self.assertEqual(result.size, (90, 146))
        self.assertEqual(result.getpixel((45, 73))[:3], (17, 34, 51))
        self.assertEqual(source, before)
