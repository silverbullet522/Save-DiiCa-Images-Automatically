"""Short, interruptible animations for the Windows gallery.

Only displayed pixels are transformed. The full resolution image and the files
in the download queue never enter this module.
"""

from __future__ import annotations

import math
import os
from time import perf_counter

from PIL import Image, ImageChops, ImageColor, ImageTk


def motion_enabled() -> bool:
    """Honor Windows' 'Animation effects' accessibility setting."""
    if os.name != "nt":
        return True
    import ctypes
    enabled = ctypes.c_int()
    ok = ctypes.windll.user32.SystemParametersInfoW(0x1042, 0, ctypes.byref(enabled), 0)
    return not ok or bool(enabled.value)


def ease_out(t: float) -> float:
    return 1 - (1 - t) ** 3


class Animator:
    """One Tk timer per surface. Replacing a keyed animation cancels its old frames."""

    def __init__(self, root):
        self.root = root
        self.enabled = motion_enabled()
        self.tracks = {}
        self.job = None

    def play(self, key, duration_ms, draw, delay_ms=0):
        if not self.enabled:
            self.tracks.pop(key, None)
            draw(1.0)
            return
        self.tracks[key] = (perf_counter() + delay_ms / 1000, duration_ms / 1000, draw)
        if self.job is None:
            self.job = self.root.after(1, self._tick)

    def _tick(self):
        now = perf_counter()
        self.job = None
        for key, track in tuple(self.tracks.items()):
            if self.tracks.get(key) is not track:
                continue
            start, duration, draw = track
            if now < start and self.enabled:
                continue
            t = min(1.0, (now - start) / duration) if self.enabled else 1.0
            if t == 1:
                del self.tracks[key]
            draw(t)
        if self.tracks and self.job is None:
            # Pillow may take most of a frame on a high DPI monitor.
            self.job = self.root.after(max(1, 16 - round((perf_counter() - now) * 1000)), self._tick)

    def clear(self):
        if self.job is not None:
            self.root.after_cancel(self.job)
            self.job = None
        self.tracks.clear()

    def cancel(self, key):
        self.tracks.pop(key, None)
        if not self.tracks:
            self.clear()


_SPECTRUM = Image.new("RGB", (13, 1))
_SPECTRUM.putdata([ImageColor.getrgb(c) for c in (
    "#000", "#070412", "#160c26", "#301632", "#1c2337", "#3d5962", "#777580",
    "#48344a", "#251528", "#282016", "#0d1615", "#010608", "#000",
)])


def foil(image: Image.Image, t: float) -> Image.Image:
    """A narrow diagonal reflection, clipped to the existing alpha channel."""
    if t <= 0 or t >= 1:
        return image
    w, h = image.size
    span = w + h * .38
    width = max(12, round(span * .36))
    start = (span + width) * t - width
    ramp = _SPECTRUM.resize((width, 1), Image.Resampling.BILINEAR)
    light = ramp.transform((w, h), Image.Transform.AFFINE, (1, .38, -start, 0, 0, 0))
    result = ImageChops.screen(image.convert("RGB"), light)
    if image.mode == "RGBA":
        result.putalpha(image.getchannel("A"))
    return result


def _scaled(image: Image.Image, factor: float) -> Image.Image:
    size = tuple(max(1, round(d * factor)) for d in image.size)
    return image if size == image.size else image.resize(size, Image.Resampling.BILINEAR)


def turn_face(image: Image.Image, angle: float) -> Image.Image:
    """Project one side of a card turned around its vertical axis, in radians."""
    if angle == 0:
        return image
    w, h = image.size
    sine = math.sin(angle)
    # Pull the card back a little as the near edge comes forward.
    k = .17 * sine
    scale = 1 - abs(k)
    extent = max(1.0, w * scale * math.cos(angle) / 2)
    left = extent / (1 - k)
    width = max(2, round(left + extent / (1 + k)))
    if width <= 3:
        return Image.new("RGBA", (width, h), "#e3d2fc")
    # Inverse homography. Both halves finish upright, with no mirrored text.
    denom = extent + k * left
    xscale = w / (2 * denom)
    yscale = extent / (scale * denom)
    mapping = (xscale * (1 - k), 0, xscale * (denom - left),
               -h * k / (2 * denom), yscale, h * (1 - yscale) / 2, -k / denom, 0)
    face = image.transform((width, h), Image.Transform.PERSPECTIVE, mapping,
                           resample=Image.Resampling.BILINEAR)
    light = 1 - .30 * abs(sine)
    return face.point([round(i * light) for i in range(256)] * 3 + list(range(256)))


def quarter_turn(image: Image.Image, view: tuple[int, int], t: float) -> Image.Image:
    """Turn the incoming fitted image clockwise without clipping its corners."""
    if t >= 1:
        return image
    angle = (1 - t) * math.pi / 2
    c, s = math.cos(angle), math.sin(angle)
    w, h = image.size
    wide, high = w * c + h * s, w * s + h * c
    scale = max(.01, min((view[0] - 2) / wide, (view[1] - 2) / high))
    if scale > 1:
        scale += (1 - scale) * t
    width, height = max(1, round(wide * scale)), max(1, round(high * scale))
    c, s = c / scale, s / scale
    return image.transform((width, height), Image.Transform.AFFINE,
                           (c, -s, (w - c * width + s * height) / 2,
                            s, c, (h - s * width - c * height) / 2),
                           resample=Image.Resampling.BILINEAR)


class CardStage:
    """Preview compositor. A high-resolution replacement joins the current turn."""

    durations = {"open": 350, "flip": 430, "rotate": 330, "next": 290, "prev": 290}

    def __init__(self, canvas):
        self.canvas = canvas
        self.motion = Animator(canvas)
        self.departing = canvas.create_image(0, 0, anchor="center")
        self.current = canvas.create_image(0, 0, anchor="center")
        self.frame = self.previous = self.photo = self.old_photo = None
        self.drawn = None
        self.pending = "open"
        self.shift = 0
        self.reverse = False

    def prepare(self, effect: str, *, reverse=False):
        self.motion.clear()
        self.previous = self.frame
        self.reverse = reverse
        if effect not in ("next", "prev"):
            self.shift = 0
        self.pending = effect if self.previous is not None else "open"
        self.canvas.itemconfigure(self.departing, image="")
        self.old_photo = None

    def stop(self):
        self.motion.clear()
        self.shift = 0
        self.previous = self.pending = self.old_photo = None
        self.canvas.itemconfigure(self.departing, image="")

    def drag(self, distance: float):
        if self.motion.tracks:
            self.stop()
        limit = self.view[0] * .65
        self.shift = max(-limit, min(limit, distance))
        self._draw(self.frame, self.center[0] + self.shift, self.center[1])

    def snap_back(self):
        distance = self.shift
        def return_to_center(t):
            self.shift = distance * (1 - ease_out(t))
            self._draw(self.frame, self.center[0] + self.shift, self.center[1])
        self.motion.play("snap", 170, return_to_center)

    def _draw(self, image, x, y):
        # A slide only changes coordinates. Avoid re-uploading both bitmaps
        # to Tk on every frame, especially on a high-DPI screen.
        if self.drawn is not image:
            self.drawn = image
            self.photo = ImageTk.PhotoImage(image)
            self.canvas.itemconfigure(self.current, image=self.photo)
        self.canvas.coords(self.current, round(x), round(y))

    def show(self, frame, origin, view):
        self.view = view
        if frame is None:
            if self.previous is not None and self.pending and self.motion.enabled:
                # Keep a dimmed copy behind the loading message until the real
                # incoming face arrives. Never flip to an empty canvas.
                waiting = self.previous.point(list(range(256)) * 3 + [i // 4 for i in range(256)])
                self._draw(waiting, view[0] / 2 + self.shift, view[1] / 2)
            else:
                self.canvas.itemconfigure(self.current, image="")
                self.drawn = self.photo = None
            return
        self.frame = frame if frame.mode == "RGBA" else frame.convert("RGBA")
        self.center = origin[0] + frame.width / 2, origin[1] + frame.height / 2
        if self.pending:
            self.effect, self.pending = self.pending, None
            self.motion.play("preview", self.durations[self.effect], self._step)
        elif not self.motion.tracks:
            self._draw(self.frame, self.center[0] + self.shift, self.center[1])

    def _step(self, t):
        if t >= 1:
            self.stop()
            self._draw(self.frame, *self.center)
            return
        width, height = self.view
        x, y = self.center
        progress = t * t * (3 - 2 * t)
        if self.effect == "flip":
            front = progress < .5
            face = self.previous if front else self.frame
            angle = math.pi * (progress if front else progress - 1)
            self._draw(turn_face(face, -angle if self.reverse else angle), x, y)
        elif self.effect == "rotate":
            self._draw(quarter_turn(self.frame, self.view, progress), x, y)
        elif self.effect == "open":
            lift = 1 - ease_out(t)
            self._draw(_scaled(foil(self.frame, t), 1 - .13 * lift), x, y + height * .075 * lift)
        else:
            direction = 1 if self.effect == "next" else -1
            shift = direction * width
            if self.old_photo is None:
                self.old_photo = ImageTk.PhotoImage(self.previous)
                self.canvas.itemconfigure(self.departing, image=self.old_photo)
            offset = self.shift * (1 - progress) - shift * progress
            self.canvas.coords(self.departing, round(x + offset), round(y))
            self._draw(self.frame, x + shift + offset, y)
