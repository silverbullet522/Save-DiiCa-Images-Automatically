import math
import unittest
from unittest.mock import Mock, patch

from PIL import Image

from gallery_motion import Animator, CardStage, foil, quarter_turn, turn_face


class FrameTests(unittest.TestCase):
    def test_reflection_tracks_diagonal_and_preserves_alpha(self):
        image = Image.new("RGBA", (160, 90), (16, 24, 54, 210))
        image.putpixel((0, 0), (0, 0, 0, 0))
        before = image.copy()
        lit = foil(image, .5)
        self.assertGreater(lit.getpixel((80, 45))[0], 70)
        self.assertEqual(lit.getpixel((12, 45)), image.getpixel((12, 45)))
        self.assertEqual(lit.getchannel("A"), image.getchannel("A"))
        self.assertEqual(image, before)
        self.assertIs(foil(image, 0), image)
        self.assertIs(foil(image, 1), image)

    def test_turn_is_edge_on_halfway_and_never_mirrors_text(self):
        face = Image.new("RGBA", (160, 250), "red")
        face.paste("blue", (80, 0, 160, 250))
        self.assertIs(turn_face(face, 0), face)
        left, right = (turn_face(face, angle) for angle in (.8, -.8))
        self.assertLess(left.width, face.width)
        self.assertEqual(left.size, right.size)
        for frame in (left, right):
            self.assertGreater(frame.getpixel((8, 125))[0], 150)
            self.assertGreater(frame.getpixel((frame.width - 8, 125))[2], 150)
        self.assertNotEqual(left.getchannel("A"), right.getchannel("A"))
        self.assertLessEqual(turn_face(face, math.pi / 2).width, 3)

    def test_quarter_turn_stays_within_window(self):
        for size, view in [((284, 181), (310, 600)), ((140, 220), (480, 240))]:
            image = Image.new("RGBA", size, "red")
            for step in range(20):
                frame = quarter_turn(image, view, step / 20)
                self.assertLessEqual(frame.width, view[0])
                self.assertLessEqual(frame.height, view[1])
            self.assertIs(quarter_turn(image, view, 1), image)


class TimerTests(unittest.TestCase):
    @patch("gallery_motion.perf_counter")
    def test_stagger_replacement_and_dropped_frames(self, clock):
        timer = Animator(Mock())
        timer.enabled = True
        previous, latest = Mock(), Mock()
        clock.return_value = 0
        timer.play("a", 250, previous)
        timer.play("a", 250, latest, 125)
        timer.root.after.assert_called_once()
        timer._tick()
        latest.assert_not_called()
        clock.return_value = .25
        timer._tick()
        latest.assert_called_once_with(.5)
        clock.return_value = 2
        timer._tick()
        latest.assert_called_with(1)
        previous.assert_not_called()
        self.assertFalse(timer.tracks)
        self.assertIsNone(timer.job)

    def test_reduced_motion_finishes_immediately(self):
        timer = Animator(Mock())
        timer.enabled = False
        update = Mock()
        timer.play("tile", 400, update, 120)
        update.assert_called_once_with(1)
        timer.root.after.assert_not_called()

    def test_cancelled_page_detaches_all_tracks(self):
        timer = Animator(Mock())
        timer.enabled = True
        update = Mock()
        timer.play("a", 100, update)
        timer.play("b", 100, update)
        timer.cancel("a")
        self.assertIn("b", timer.tracks)
        timer.clear()
        timer.root.after_cancel.assert_called_once()
        self.assertIsNone(timer.job)
        self.assertFalse(timer.tracks)
        update.assert_not_called()


@patch("gallery_motion.ImageTk.PhotoImage", side_effect=lambda image: image)
class PreviewAnimationTests(unittest.TestCase):
    def setUp(self):
        self.stage = CardStage(Mock())
        self.stage.motion.enabled = True
        self.view = (320, 580)
        self.front = Image.new("RGBA", (300, 500), "blue")
        self.back = Image.new("RGBA", (300, 500), "red")

    def show(self, image):
        self.stage.show(image, (10, 40), self.view)

    def test_slow_back_and_late_high_resolution_image_share_a_turn(self, photo):
        self.show(self.front)
        self.stage.prepare("flip")
        self.show(None)
        self.assertFalse(self.stage.motion.tracks)
        self.assertEqual(self.stage.pending, "flip")
        self.show(self.back.copy())
        track = self.stage.motion.tracks["preview"]
        self.stage._step(.27)
        self.assertGreater(self.stage.photo.getpixel((30, 250))[2], 0)
        self.show(self.back)
        self.assertIs(self.stage.motion.tracks["preview"], track)
        self.stage._step(.73)
        self.assertGreater(self.stage.photo.getpixel((30, 250))[0], 0)
        self.stage._step(1)
        self.assertIs(self.stage.photo, self.back)
        self.assertIsNone(self.stage.previous)
        self.assertFalse(self.stage.motion.tracks)

    def test_interrupt_slide_and_snap_back(self, photo):
        self.show(self.front)
        self.stage.drag(-90)
        self.stage.prepare("next")
        self.show(self.back)
        self.stage._step(.5)
        self.assertIs(self.stage.old_photo, self.front)
        self.stage.drag(40)
        self.assertIsNone(self.stage.old_photo)
        self.assertFalse(self.stage.motion.tracks)
        self.stage.motion.enabled = False
        self.stage.snap_back()
        self.assertEqual(self.stage.shift, 0)
        self.assertIs(self.stage.photo, self.back)

    def test_reduced_motion_never_keeps_an_outgoing_face(self, photo):
        self.stage.motion.enabled = False
        self.show(self.front)
        for effect in ("next", "flip", "prev", "rotate"):
            self.stage.prepare(effect)
            self.show(self.back)
            self.assertIs(self.stage.photo, self.back)
            self.assertIsNone(self.stage.previous)
            self.assertIsNone(self.stage.old_photo)
            self.assertIsNone(self.stage.motion.job)
