"""Render the native draw cues. The web client synthesizes the same score in memory.

Run `python tools/generate_draw_sounds.py --demo` to also hear each tier in
isolation, a ten-card sequence, and the full-collection fanfare.
"""

from __future__ import annotations

import argparse
from array import array
from math import cos, exp, log10, pi, sin, sqrt, tau
from pathlib import Path
from random import Random
import sys
import wave

ROOT = Path(__file__).resolve().parents[1]
RATE = 24_000
# Allow an extra 1.5 dB for coherent peaks when rapid reveals overlap.
HEADROOM = 10 ** (-1.5 / 20)

# D major pentatonic. The short cues can sound in any order, including
# simultaneous tails from a ten-card reveal. Pitches use MIDI note numbers.
D3, A3, D4, E4, FS4, A4, B4 = 50, 57, 62, 64, 66, 69, 71
D5, E5, FS5, A5, B5, D6, FS6 = 74, 76, 78, 81, 83, 86, 90

# Duration in milliseconds, peak amplitude, then chimes (onset ms, note, strength).
SCORE = {
    "deal": (250, .205, [(12, D4, .32), (67, A4, .17)]),
    "n": (170, .172, [(0, D5, 1)]),
    "r": (260, .198, [(0, FS5, .92), (49, A5, .59)]),
    "sr": (430, .225, [(0, A4, .82), (41, D5, .90), (87, B5, .50)]),
    "ur": (700, .254, [(0, D5, .92), (48, FS5, .73), (101, A5, .58),
                        (169, D6, .45), (277, A5, .20)]),
    "limited": (1080, .285, [(0, A4, .96), (38, D5, .82), (82, FS5, .65),
                              (130, A5, .60), (187, B5, .45), (250, D6, .48),
                              (326, FS6, .29), (408, D6, .22), (526, A5, .16)]),
    "complete": (1500, .34, [(0, E5, .82), (96, A5, .65), (204, B5, .62),
                              (360, D5, 1), (377, FS5, .74), (395, A5, .58),
                              (432, D6, .58), (620, FS6, .23), (754, D6, .23)]),
}


def _chime(out, start, note, strength, decay):
    """Felt mallet on glass. The bright inharmonic overtones die out first."""
    offset = start * RATE // 1000
    freq = 440 * 2 ** ((note - 69) / 12)
    for i in range(offset, len(out)):
        t = (i - offset) / RATE
        phase = tau * freq * t + .04 * (1 - exp(-140 * t))
        tail = exp(-t / decay)
        tone = sin(phase) + .24 * sin(phase * .5) + .13 * tail * sin(phase * 2.01)
        bell = .085 * sin(phase * 2.76) + .049 * sin(phase * 4.13)
        out[i] += strength * min(1, t / .0035) * tail * (tone + bell * exp(-42 * t))


def _strings(out, start, chord, strength):
    """Soft, slightly detuned voices below the chimes."""
    offset = start * RATE // 1000
    for j, note in enumerate(chord):
        freq = 440 * 2 ** ((note - 69) / 12)
        for i in range(offset, len(out)):
            t = (i - offset) / RATE
            phase = tau * freq * t + .04 * sin(tau * 5.3 * t + j)
            envelope = (1 - exp(-28 * t)) * exp(-3.7 * t)
            out[i] += strength * envelope * (
                sin(phase) + .48 * sin(phase * 1.005) + .15 * sin(phase * 2.001))


def _brush(out, start, duration, strength, rng):
    """A paper flick made with swept, band-limited noise and a very soft low tap."""
    offset = start * RATE // 1000
    count = duration * RATE // 1000
    low = high = 0.
    for i in range(count):
        position = i / count
        low += (.15 + .39 * position) * (rng.uniform(-1, 1) - low)
        high += .078 * (low - high)
        tap = .29 * sin(tau * (237 - 115 * position) * i / RATE)
        out[offset+i] += strength * sin(pi * position) ** 2 * (low - high + tap)


def render(name: str) -> list[float]:
    length, peak, notes = SCORE[name]
    out = [0.] * (length * RATE // 1000)
    rng = Random(name)
    if name == "deal":
        _brush(out, 0, 138, .97, rng)
        _brush(out, 46, 114, .63, rng)
        _brush(out, 96, 103, .44, rng)
    else:
        _brush(out, 0, 31, .26, rng)
    for start, note, strength in notes:
        _chime(out, start, note, strength, min(.222, length / 4040))
    if name == "sr":
        _strings(out, 0, (D4, FS4), .102)
    elif name in ("ur", "limited"):
        _strings(out, 0, (D3, A3, FS4, B4), .17)
        _brush(out, 31, 210, .095, rng)
        if name == "limited":
            _strings(out, 228, (D4, E4, A4), .088)
    elif name == "complete":
        _strings(out, 0, (A3, E4, B4), .12)
        _strings(out, 349, (D3, A3, D4, FS4), .215)
        _brush(out, 200, 261, .12, rng)
    # Fixed early reflections keep the tail compact on small speakers.
    if length >= 260:
        for ms, gain in ((29, .11), (53, .075), (83, .047)):
            lag = ms * RATE // 1000
            for i in range(lag, len(out)):
                out[i] += out[i-lag] * gain
    fade = min(len(out) // 3, RATE // 8)
    for i in range(fade):
        out[-1-i] *= .5 - .5 * cos(pi * i / fade)
    scale = peak * HEADROOM / max(map(abs, out))
    return [sample * scale for sample in out]


def sequence(sounds, events):
    out = [0.] * max(at * RATE // 1000 + len(sounds[name]) for at, name in events)
    for at, name in events:
        offset = at * RATE // 1000
        for i, sample in enumerate(sounds[name]):
            out[offset+i] += sample
    return out


def write(path, samples):
    peak = max(map(abs, samples))
    if not 0 < peak < 1 or samples[0] != 0 or samples[-1] != 0:
        raise ValueError(f"Invalid audio envelope for {path}")
    pcm = array("h", (round(sample * 32767) for sample in samples))
    if sys.byteorder == "big":
        pcm.byteswap()
    path.parent.mkdir(parents=True, exist_ok=True)
    with wave.open(str(path), "wb") as file:
        file.setparams((1, 2, RATE, 0, "NONE", "not compressed"))
        file.writeframes(pcm.tobytes())
    rms = sqrt(sum(x*x for x in samples) / len(samples))
    print(f"{path.name:24} {len(samples)/RATE:5.3f}s  peak {20*log10(peak):5.1f} dBFS"
          f"  RMS {20*log10(rms):5.1f} dBFS")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--demo", action="store_true", help="also write a local listening reel")
    args = parser.parse_args()
    sounds = {name: render(name) for name in SCORE}
    for name, samples in sounds.items():
        write(ROOT / "assets" / "sounds" / (name + ".wav"), samples)
    if args.demo:
        events = [(0, "deal"), (500, "n"), (1000, "r"), (1550, "sr"),
                  (2200, "ur"), (3150, "limited"), (4600, "deal")]
        ten = ("n", "r", "n", "sr", "n", "r", "n", "ur", "r", "limited")
        events.extend((5050 + i*130, name) for i, name in enumerate(ten))
        events.append((7600, "complete"))
        write(ROOT / "build" / "draw-sounds-demo.wav", sequence(sounds, events))


if __name__ == "__main__":
    main()
