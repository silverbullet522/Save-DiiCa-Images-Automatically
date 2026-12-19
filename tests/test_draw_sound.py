import ctypes
from io import BytesIO
import struct
import unittest
from unittest.mock import Mock, patch
import wave

import draw_sound
from draw_sound import Cue, DrawSound, _clip, _mix, reveal_cues
from draw_window import DrawWindow


def samples(data):
    with wave.open(BytesIO(data), "rb") as stream:
        count = stream.getnframes()
        return struct.unpack(f"<{count}h", stream.readframes(count))


class RevealTests(unittest.TestCase):
    def test_solo_follows_card_turn_instead_of_regular_single_flip(self):
        self.assertEqual(reveal_cues(["n"], 1140, 0, False),
                         [Cue(0, "deal", .75), Cue(round(1140 * .425), "n", .7)])
        cues = reveal_cues(["ur"], 2125, 0, False)
        self.assertEqual([cue.name for cue in cues], ["deal", "charge", "ur"])
        self.assertEqual(cues[2].delay, round(2125 * .38))
        self.assertEqual(cues[2].delay - cues[1].delay, 410)

    def test_sr_plays_once_and_surrounding_flips_are_quieter(self):
        cues = reveal_cues(["n", "sr", "sr", "r"] + ["n"] * 6, 2450, 0, False)
        self.assertEqual([cue.name for cue in cues[:5]], ["deal", "n", "sr", "spark", "r"])
        self.assertLess(cues[1].gain, cues[-1].gain)
        self.assertLess(cues[3].gain, cues[2].gain)

    def test_multi_ur_round_has_one_impact_and_no_clipping(self):
        cues = reveal_cues(["sr", "ur", "ur"] + ["n"] * 7, 3085, .38, True)
        self.assertEqual([cue.name for cue in cues[:6]], ["deal", "charge", "ur"] + ["spark"] * 3)
        self.assertLess(max(map(abs, samples(_mix(cues)[0]))), 30_000)

    def test_manual_skip_stops_audio_and_reduced_motion_only_plays_result(self):
        for reduced, complete in [(False, False), (False, True), (True, False), (True, True)]:
            win = Mock(phase="waiting" if reduced else "playing", wait_job=None)
            win.scene.motion.enabled = not reduced
            win.scene.complete = complete
            win.scene.best.tier = "ur"
            DrawWindow.skip(win)
            win.sound.stop.assert_called_once()
            win.scene.skip.assert_called_once()
            if reduced:
                win._play.assert_called_once_with([Cue(0, "complete", .78) if complete else Cue(0, "ur", .83)])
            else:
                win._play.assert_not_called()


class CueMixTests(unittest.TestCase):
    def test_all_nine_assets_are_playable_pcm(self):
        for name in ("deal", "n", "r", "sr", "ur", "limited", "complete", "charge", "spark"):
            with self.subTest(name=name):
                data, duration = _mix([Cue(0, name)])
                with wave.open(BytesIO(data), "rb") as stream:
                    self.assertEqual(stream.getparams()[:3], (1, 2, 24000))
                    self.assertEqual(stream.getnframes(), round(duration * 24000))
                clip = samples(data)
                self.assertTrue(any(clip))
                self.assertEqual((clip[0], clip[-1]), (0, 0))

    def test_overlap_is_added_and_longest_tail_survives(self):
        data, duration = _mix([Cue(101, "n", .32), Cue(1, "limited")])
        self.assertAlmostEqual(duration, 2.021)
        expected = [0] * 24 + list(_clip("limited"))
        for index, value in enumerate(_clip("n"), 101 * 24):
            expected[index] += round(value * .32)
        self.assertEqual(samples(data), tuple(expected))

    def test_ten_simultaneous_reveals_preserve_dynamic_range(self):
        data, _ = _mix([Cue(0, "limited")] * 10)
        clip = samples(data)
        self.assertEqual(max(map(abs, clip)), 30_000)
        original = _clip("limited")
        gain = 30_000 / max(map(abs, original))
        self.assertTrue(all(abs(a * gain - b) <= .51 for a, b in zip(original, clip)))

    def test_skips_unknown_and_broken_cues(self):
        self.assertEqual(_mix([Cue(-5, "n"), Cue(0, "../other")]), (b"", 0.))
        with patch.object(draw_sound, "_clip", side_effect=[wave.Error(), FileNotFoundError(), [10]]):
            data, _ = _mix([Cue(0, "n"), Cue(0, "r"), Cue(0, "sr")])
        self.assertEqual(samples(data), (10,))


class DrawSoundTests(unittest.TestCase):
    def setUp(self):
        self.sound = DrawSound()
        self.device = Mock(return_value=True)
        # Drive the worker explicitly to reproduce stop/replacement races without
        # wall-clock sleeps, an audio device or any real playback.
        self.enterContext(patch.object(draw_sound, "_player", return_value=self.device))
        self.thread = self.enterContext(patch.object(draw_sound.threading, "Thread"))
        self.addCleanup(self.sound.stop)

    def queued(self, name="ur"):
        self.sound.play([Cue(0, name)])
        args = self.thread.call_args.kwargs
        self.assertTrue(args["daemon"])
        self.thread.return_value.start.assert_called()
        cues, done = args["args"]
        done.wait = Mock()
        return lambda: args["target"](cues, done), done

    def test_async_buffer_survives_until_stop(self):
        run, done = self.queued()
        self.device.assert_not_called()

        def during_playback(timeout):
            buffer, _, flags = self.device.call_args.args
            self.assertEqual(ctypes.string_at(buffer, 4), b"RIFF")
            self.assertEqual(flags, 7)
            self.assertGreater(timeout, .70)
            self.sound.stop()
            self.sound.stop()
            self.assertTrue(done.is_set())

        done.wait.side_effect = during_playback
        run()
        self.assertEqual(self.device.call_count, 2)
        self.device.assert_called_with(None, None, 0)

    def test_stale_mix_cannot_restart_audio(self):
        run, _ = self.queued()
        with patch.object(draw_sound, "_mix", side_effect=lambda _: (self.sound.stop() or b"pcm", 1)):
            run()
        self.device.assert_not_called()

    def test_replacing_playing_round_cancels_only_old_work(self):
        run, first = self.queued()
        first.wait.side_effect = lambda _: self.sound.play([Cue(10, "complete")])
        run()
        self.assertTrue(first.is_set())
        self.assertEqual(self.device.call_count, 2)
        self.device.assert_called_with(None, None, 0)
        self.assertIsNotNone(self.sound._round)
        self.sound.play([])
        self.assertIsNone(self.sound._round)

    def test_natural_finish_releases_player(self):
        run, done = self.queued()
        run()
        done.wait.assert_called_once()
        self.device.assert_called_with(None, None, 0)
        self.assertIsNone(self.sound._active)
        self.assertIsNone(self.sound._round)

    def test_device_failure_does_not_escape_worker(self):
        for result in (False, OSError("audio unavailable")):
            self.device.side_effect = [result]
            run, done = self.queued()
            run()
            done.wait.assert_not_called()
            self.assertIsNone(self.sound._round)
            self.assertIsNone(self.sound._active)
