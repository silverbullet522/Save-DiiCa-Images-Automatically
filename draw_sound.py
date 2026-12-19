"""Windows draw cues. Mix one round off the Tk thread and play it from memory."""

from __future__ import annotations

from array import array
import ctypes
from functools import lru_cache
from io import BytesIO
import os
from pathlib import Path
import sys
import threading
import wave

_SOUNDS = Path(__file__).resolve().parent / "assets" / "sounds"
_NAMES = frozenset(("deal", "n", "r", "sr", "ur", "limited", "complete"))
_RATE = 24_000
_FLAGS = 0x0004 | 0x0002 | 0x0001  # SND_MEMORY | SND_NODEFAULT | SND_ASYNC


@lru_cache(maxsize=len(_NAMES))
def _clip(name: str) -> array:
    with wave.open(str(_SOUNDS / f"{name}.wav"), "rb") as stream:
        if (stream.getnchannels(), stream.getsampwidth(), stream.getframerate()) != (1, 2, _RATE):
            raise ValueError("Unexpected draw sound format")
        samples = array("h", stream.readframes(stream.getnframes()))
        if sys.byteorder != "little":
            samples.byteswap()
        return samples


def _mix(cues) -> tuple[bytes, float]:
    """Sum overlapping tails in wide integers, then attenuate the entire round if needed."""
    mix = []
    for delay, name in cues:
        if name not in _NAMES or delay < 0:
            continue
        try:
            samples = _clip(name)
        except (OSError, EOFError, ValueError, wave.Error):
            continue  # A missing asset should not silence the remaining cues.
        offset = int(delay * _RATE / 1000)
        end = offset + len(samples)
        if end > len(mix):
            mix.extend([0] * (end - len(mix)))
        for i, sample in enumerate(samples, offset):
            mix[i] += sample
    if not mix:
        return b"", 0.
    peak = max(max(mix), -min(mix))
    if peak > 30_000:
        gain = 30_000 / peak
        pcm = array("h", (round(sample * gain) for sample in mix))
    else:
        pcm = array("h", mix)
    if sys.byteorder != "little":
        pcm.byteswap()
    out = BytesIO()
    with wave.open(out, "wb") as stream:
        stream.setparams((1, 2, _RATE, 0, "NONE", "not compressed"))
        stream.writeframes(pcm.tobytes())
    return out.getvalue(), len(mix) / _RATE


@lru_cache(maxsize=1)
def _player():
    if os.name != "nt":
        return None
    # winsound rejects asynchronous playback of in-memory WAVs. Keep the buffer
    # alive ourselves and pass its address directly to the Unicode WinMM API.
    play = ctypes.WinDLL("winmm").PlaySoundW
    play.argtypes = (ctypes.c_void_p, ctypes.c_void_p, ctypes.c_uint)
    play.restype = ctypes.c_int
    return play


class DrawSound:
    def __init__(self):
        self._lock = threading.Lock()
        self._round: threading.Event | None = None
        self._active = None

    def play(self, cues: list[tuple[int, str]]) -> None:
        """Replace any pending or audible round. Times are relative milliseconds."""
        with self._lock:
            self._stop_locked()
            if not cues:
                return
            done = self._round = threading.Event()
        threading.Thread(target=self._run, args=(tuple(cues), done), daemon=True).start()

    def stop(self) -> None:
        with self._lock:
            self._stop_locked()

    def _stop_locked(self):
        done, active = self._round, self._active
        self._round = self._active = None
        if done is None:
            return
        try:
            if active is None or active(None, None, 0):
                done.set()
        except OSError:
            # Leave the previous worker holding its buffer until natural expiry.
            pass

    def _run(self, cues, done):
        try:
            play = _player()
            if play is None or done.is_set():
                return
            data, duration = _mix(cues)
            if not data:
                return
            buffer = ctypes.create_string_buffer(data)
            with self._lock:
                # A skip, close or newer draw can supersede a mix in flight.
                if self._round is not done or not play(buffer, None, _FLAGS):
                    return
                self._active = play
            # WinMM borrows the memory. This worker retains it until PlaySoundW
            # has stopped or the complete tail has played, even if the UI closes.
            done.wait(duration + .25)
        except OSError:
            pass  # Sound is optional on machines without a working audio device.
        finally:
            with self._lock:
                if self._round is done:
                    self._stop_locked()
