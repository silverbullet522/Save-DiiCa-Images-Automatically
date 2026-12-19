"""The canvas used for a simulated reveal. Animation never decides the result."""
from __future__ import annotations

import math
import tkinter as tk

from PIL import Image, ImageDraw, ImageOps, ImageTk

from draw_art import card_back, star_stage
from draw_pool import Hit, NAMES
from gallery_motion import Animator, ease_out, foil, turn_face
from gallery_ui import fit_text, measure_font, px, round_corners, ui_font


# Every tier adds a layer of light to the reveal.
PALETTES = {
    "n": ("#b6d8ff", "#edf5ff"),
    "r": ("#6df8e8", "#b2f6ff", "#4ea5ff"),
    "sr": ("#ff9edf", "#c583ff", "#fff0fa"),
    "ur": ("#ffda78", "#ff984f", "#fff5ca"),
    "limited": ("#ff94dc", "#bc9cff", "#72eaff", "#89ffd9", "#ffe48c", "#ff939e"),
}
GRADES = tuple(PALETTES)
INK = "#f9f5ff"
LILAC = "#d5c7f4"


def bound(value):
    return max(0., min(1., value))


def frame_photo(image, size, tier):
    """Fit the full thumbnail inside a thin foil edge without cropping the artwork."""
    w, h = size
    edge = max(2, round(w / 64))
    inside = w - 2 * edge, h - 2 * edge
    image = ImageOps.contain(image, inside, Image.Resampling.LANCZOS)
    palette = PALETTES[tier]
    border = Image.new("RGB", (len(palette) + 1, 1))
    border.putdata([tuple(bytes.fromhex(code[1:])) for code in (*palette, palette[0])])
    face = border.resize(size, Image.Resampling.BILINEAR)
    face.paste("#171429", (edge, edge, w - edge, h - edge))
    corner = max(3, w // 16)
    image = round_corners(image, max(1, corner - edge))
    face.paste(image, ((w - image.width) // 2, (h - image.height) // 2), image)
    return round_corners(face, max(3, w // 16))


def aura(size, tier):
    w, h = size
    grade = GRADES.index(tier)
    alpha = Image.new("L", (100, 132))
    pen = ImageDraw.Draw(alpha)
    for i in range(23):
        pen.rounded_rectangle((i, i, 99 - i, 131 - i), radius=24 - i,
                              fill=round((i / 22) ** 2 * (90 + grade * 30)))
    glow = Image.new("RGBA", alpha.size, PALETTES[tier][0])
    glow.putalpha(alpha)
    return glow.resize((round(w * 1.62), round(h * 1.4)), Image.Resampling.BILINEAR)


class DrawStage(tk.Canvas):
    def __init__(self, parent, preview, done):
        super().__init__(parent, highlightthickness=0, bd=0, bg="#100e25", takefocus=True)
        self.preview = preview
        self.done = done
        self.motion = Animator(self)
        self.hits: tuple[Hit, ...] = ()
        self.images = {}
        self.focused = 0
        self.status = "正在读取卡池…"
        self.size = (0, 0)
        self.progress = 1.
        self.complete = False
        self.cache = {}
        self.resize = None
        self.bind("<Configure>", self._layout)
        self.bind("<Left>", lambda _: self.focus_hit(-1))
        self.bind("<Right>", lambda _: self.focus_hit(1))
        self.bind("<Return>", lambda _: self.open_hit(self.focused))
        self.bind("<FocusIn>", lambda _: self.redraw())
        self.bind("<FocusOut>", lambda _: self.redraw())
        self.tag_bind("hit", "<Enter>", lambda _: self.configure(cursor="hand2"))
        self.tag_bind("hit", "<Leave>", lambda _: self.configure(cursor=""))
        self.tag_bind("hit", "<Button-1>", self._clicked)

    def _clicked(self, event):
        for tag in self.gettags("current"):
            if tag.startswith("hit-"):
                self.open_hit(int(tag[4:]))
                break

    def open_hit(self, index):
        if self.hits and self.progress == 1:
            self.focused = index
            self.preview(index)

    def focus_hit(self, delta):
        if self.hits and self.progress == 1:
            self.focused = (self.focused + delta) % len(self.hits)
            self.redraw()

    def _layout(self, event):
        if self.resize:
            self.after_cancel(self.resize)
        self.resize = self.after(55, self._resize)

    def _resize(self):
        self.resize = None
        size = self.winfo_width(), self.winfo_height()
        if min(size) < 60 or size == self.size:
            return
        self.size = size
        self.cache.clear()
        self.delete("all")
        self.background = ImageTk.PhotoImage(star_stage(*size))
        self.create_image(0, 0, image=self.background, anchor="nw")
        self.redraw()

    def close(self):
        self.motion.clear()
        if self.resize:
            self.after_cancel(self.resize)
            self.resize = None

    def set_status(self, status):
        self.status = status
        self.redraw()

    def deal(self, hits):
        self.configure(cursor="")
        self.hits = hits
        self.best = max(hits, key=lambda hit: GRADES.index(hit.tier))
        self.focused = 0
        self.images.clear()
        self.cache.clear()
        self.progress = 0.

    def reveal(self, play):
        grade = GRADES.index(self.best.tier)
        duration = (1140 if len(self.hits) == 1 else 2100) + grade * 175
        if grade >= 3:
            duration += (grade - 2) * 460
        # Align the chimes with each midpoint of the flips in redraw().
        cues = [(0, "deal")]
        split = self._spotlight_share()
        if split:
            cues.append((round(duration * split * .38), self.best.tier))
        for index, hit in enumerate(self.hits):
            t = .3325 + index * .052 if len(self.hits) > 1 else .425
            if split:
                t = split + (1 - split) * t
            cues.append((round(duration * t), hit.tier))
        if self.complete:
            cues.append((duration, "complete"))
        play(cues)
        self.motion.play("reveal", duration, self._step)

    def _spotlight_share(self):
        if len(self.hits) == 1:
            return 0.
        return {"ur": .38, "limited": .44}.get(self.best.tier, 0.)

    def _step(self, progress):
        self.progress = progress
        self.redraw()
        if progress >= 1:
            self.done()

    def skip(self):
        self.motion.clear()
        self._step(1.)

    def put(self, item_id, image):
        self.images[item_id] = image
        if self.progress == 1:
            self.redraw()

    def _picture(self, key, x, y, make, tags=()):
        if key is None:
            photo = ImageTk.PhotoImage(make())
            self.transient.append(photo)
        else:
            if key not in self.cache:
                self.cache[key] = ImageTk.PhotoImage(make())
            photo = self.cache[key]
        self.create_image(round(x), round(y), image=photo, tags=("scene", *tags))

    def _text(self, x, y, value, size=10, color=INK, bold=True, tags=()):
        self.create_text(x, y, text=value, fill=color, font=ui_font(size, bold),
                         tags=("scene", *tags))

    def _fan(self, width, height):
        cx, cy = width / 2, height * .48
        scale = min(height * .55, width * .6, px(320))
        w, h = round(scale * .636), round(scale)
        for side in (-1, 1, 0):
            self._picture(("back", side), cx + side * w * .68, cy + abs(side) * h * .08,
                          lambda: card_back(w, h).rotate(-side * 15, Image.Resampling.BICUBIC, expand=True))
        self._text(cx, height * .099, "✦    S T A R L I G H T    ✦", 10, "#ffdf9c")
        self._text(cx, height * .9, self.status, 11, INK)

    def _burst(self, x, y, size, tier, index, phase):
        if not 0 < phase < 1:
            return
        grade = GRADES.index(tier)
        palette = PALETTES[tier]
        power = math.sin(math.pi * phase)
        distance = ease_out(phase)
        # Sample deterministic angles so each fleck travels the same path on every frame.
        for i in range((5, 9, 14, 24, 36)[grade]):
            a = index + i * 2.4 + phase * .22
            u, v = math.cos(a), math.sin(a)
            color = palette[i % len(palette)]
            radius = size * (.44 + (.4 + .09 * grade + .065 * (i % 5)) * distance)
            sx, sy = x + radius * u, y + radius * v * 1.23
            r = power * (.012 + .004 * (i % 5)) * size
            if grade >= 3 and i % 3 == 0:
                self.create_line(sx, sy, sx - u * r * 8, sy - v * r * 8, fill=color,
                                 width=max(1, r / 3), tags="scene")
            else:
                self.create_polygon(sx, sy-r*1.5, sx+r*.25, sy-r*.25, sx+r, sy,
                                    sx+r*.25, sy+r*.25, sx, sy+r*1.5, sx-r*.25, sy+r*.25,
                                    sx-r, sy, sx-r*.25, sy-r*.25, fill=color, tags="scene")
        if grade >= 2:
            for ring in range(grade - 1):
                radius = size * (.68 + distance * .54 + ring * .15)
                for i, color in enumerate(palette):
                    part = 360 / len(palette)
                    self.create_arc(x-radius, y-radius, x+radius, y+radius,
                                    start=phase * 105 + part * i, extent=part * .73,
                                    outline=color, style="arc", width=max(1, size * power / 145),
                                    tags="scene")

    def _face(self, hit, size):
        source = self.images.get(hit.item.id)
        if source is None:
            return card_back(*size, hit.tier)
        key = ("face", hit.item.id, size)
        if key not in self.cache:
            self.cache[key] = frame_photo(source, size, hit.tier)
        return self.cache[key]

    def _card(self, index, hit, center, size, turn, settled, *, feature=False):
        x, y = center
        w, h = size
        tier = hit.tier
        grade = GRADES.index(tier)
        front = turn >= .5
        active = turn > 0
        tags = ("hit", "hit-" + str(index)) if settled else ()
        if active:
            self._picture(("glow", tier, size), x, y, lambda: aura(size, tier))
        self._burst(x, y, w, tier, index, (turn - .34) / 1.06)
        if not front:
            code = tier if active else "sealed"
            face = card_back(w, h, code)
            key = ("back", code, size)
        else:
            face = self._face(hit, size)
            key = ("shown", hit.item.id, hit.item.id in self.images, size)
        if 0 < turn < 1:
            p = turn * turn * (3 - 2 * turn)
            angle = (p - 1 if front else p) * math.pi
            face = turn_face(face, angle)
            key = None
        elif grade >= 1 and 1 <= turn < 1.34:
            face = foil(face, (turn - 1) / .34)
            key = None
        self._picture(key, x, y, lambda: face, tags)
        if not front or turn < .81:
            return
        if settled and self.focus_get() is self and self.focused == index:
            self.create_rectangle(x-w/2-3, y-h/2-3, x+w/2+3, y+h/2+3,
                                  outline="#fff", width=1, dash=(4, 3), tags="scene")
        if hit.new:
            self._text_badge(x - w/2 + px(15), y - h/2 + px(6), "NEW", "#fce5a1", tags)
        color = PALETTES[tier][0]
        name = NAMES[tier]
        if len(self.hits) == 1 or feature:
            self._text(x, y+h/2+px(21), "✦   " + name + "   ✦", 12, color, tags=tags)
            self._text(x, y+h/2+px(46), fit_text(hit.item.title, measure_font(11, True),
                       self.size[0] - px(40)), 11, tags=tags)
        else:
            room = max(0, w - px(29))
            title = fit_text(hit.item.title, measure_font(8, True), room)
            self._text(x, y+h/2+px(13), f"{name}  {title}" if title else name, 8, color, tags=tags)

    def _text_badge(self, x, y, text, bg, tags):
        self.create_line(x-px(12), y, x+px(12), y, fill=bg, width=px(16), capstyle="round",
                         tags=("scene", *tags))
        self._text(x, y, text, 7, "#422649", tags=tags)

    def _spotlight(self, phase, grade):
        """Give the highest UR or Limited card a short solo before the full spread."""
        width, height = self.size
        x, y = width / 2, height / 2 - px(10)
        tier = self.best.tier
        palette = PALETTES[tier]
        radius = min(height * .47, width * .41)
        count = 20 if grade == 3 else 32
        for i in range(count):
            angle = (i / count + .085 * phase) * math.tau
            u, v = math.cos(angle), math.sin(angle)
            distance = radius * (.95 + .17 * math.sin(i * 3 + phase * math.tau))
            color = palette[i % len(palette)]
            end = distance * (1.06 + .12 * (i % 3))
            self.create_line(x + u*distance, y + v*distance, x + u*end, y + v*end,
                             fill=color, width=max(1, px(1.4)), tags="scene")
        self._burst(x, y, radius * .83, tier, 0, phase)
        if grade == 4:
            self._burst(x, y, radius * .68, tier, 5, (phase + .42) % 1)
        self._text(x, px(22), "✦   彩 虹 限 定   ✦" if grade == 4 else "✦   U L T R A   R A R E   ✦",
                   12, palette[0])
        h = max(52, min(height - px(152), round(width * .84), px(448)))
        self._card(0, self.best, (x, y), (round(h*.636), h), (phase - .1) / .56, False, feature=True)

    def redraw(self):
        width, height = self.size
        if not width:
            return
        self.delete("scene")
        self.transient = []
        if not self.hits:
            self._fan(width, height)
            return
        p = self.progress
        ten = len(self.hits) == 10
        grade = GRADES.index(self.best.tier)
        if grade >= 3 and p < 1:
            if not ten:
                self._spotlight(p, grade)
                return
            # After the solo, deal the original batch in its original random order.
            split = self._spotlight_share()
            if p < split:
                self._spotlight(p / split, grade)
                return
            p = (p - split) / (1 - split)
        if ten:
            step = min((width - px(30)) / 5, (height - px(77)) * .355)
            row = (height - px(56)) / 2
            h = max(44, min(int(row - px(35)), int(step * 1.33)))
        else:
            h = max(52, min(height - px(152), round(width * .84), px(448)))
        w = round(h * .636)
        cx, cy = width / 2, height / 2
        if p == 1:
            fresh = sum(hit.new for hit in self.hits)
            heading = ("十连结果" if ten else "单抽结果") + (f"   ·   新卡 {fresh} 张" if fresh else "")
            if self.complete:
                heading = "✦    恭喜集齐全套    ✦"
        else:
            heading = "✦    星 光 揭 晓    ✦"
        self._text(cx, px(20), heading, 11, "#f5deff")
        for i, hit in enumerate(self.hits):
            if ten:
                x, y = cx + (i % 5 - 2) * step, px(25) + (i // 5 + .5) * row
                deal = ease_out(bound((p - i * .011) / .185))
                x = cx + (x - cx) * deal
                y = cy + (y - cy) * deal
                turn = (p - .23 - i * .052) / .205
            else:
                x, y = cx, cy - px(10) + (1 - ease_out(bound(p / .19))) * h * .17
                turn = (p - .15) / .55
            self._card(i, hit, (x, y), (w, h), turn, p == 1)
        if p == 1:
            hint = "点击卡片查看大图" if all(hit.item.id in self.images for hit in self.hits) else "卡面未载入时显示卡背，点击可查看原图"
            self._text(cx, height - px(16), hint, 9, LILAC, False)
