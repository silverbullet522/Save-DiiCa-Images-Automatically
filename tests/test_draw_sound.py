import ctypes
from io import BytesIO
import struct
import unittest
from unittest.mock import Mock, patch
import wave

import draw_sound
from draw_sound import DrawSound, _clip, _mix


def samples(data):
    with wave.open(BytesIO(data), "rb") as stream:
        count = stream.getnframes()
        return struct.unpack(f"<{count}h", stream.readframes(count))


class CueMixTests(unittest.TestCase):
    def test_all_seven_assets_are_playable_pcm(self):
        for name in ("deal", "n", "r", "sr", "ur", "limited", "complete"):
            with self.subTest(name=name):
                data, duration = _mix([(0, name)])
                with wave.open(BytesIO(data), "rb") as stream:
                    self.assertEqual(stream.getparams()[:3], (1, 2, 24000))
                    self.assertEqual(stream.getnframes(), round(duration * 24000))
                clip = samples(data)
                self.assertTrue(any(clip))
                self.assertEqual((clip[0], clip[-1]), (0, 0))

    def test_overlap_is_added_and_longest_tail_survives(self):
        data, duration = _mix([(101, "n"), (1, "limited")])
        self.assertAlmostEqual(duration, 1.081)
        expected = [0] * 24 + list(_clip("limited"))
        for index, value in enumerate(_clip("n"), 101 * 24):
            expected[index] += value
        self.assertEqual(samples(data), tuple(expected))

    def test_ten_simultaneous_reveals_preserve_dynamic_range(self):
        data, _ = _mix([(0, "limited")] * 10)
        clip = samples(data)
        self.assertEqual(max(map(abs, clip)), 30_000)
        original = _clip("limited")
        gain = 30_000 / max(map(abs, original))
        self.assertTrue(all(abs(a * gain - b) <= .51 for a, b in zip(original, clip)))

    def test_skips_unknown_and_broken_cues(self):
        self.assertEqual(_mix([(-5, "n"), (0, "../other")]), (b"", 0.))
        with patch.object(draw_sound, "_clip", side_effect=[wave.Error(), FileNotFoundError(), [10]]):
            data, _ = _mix([(0, "n"), (0, "r"), (0, "sr")])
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
        self.sound.play([(0, name)])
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
        first.wait.side_effect = lambda _: self.sound.play([(10, "complete")])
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
