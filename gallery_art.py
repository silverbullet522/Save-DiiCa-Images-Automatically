"""Scalable artwork for the Tk gallery. Coordinates are independent of Windows DPI."""

from __future__ import annotations

from functools import lru_cache
from pathlib import Path

from PIL import Image, ImageDraw


def _ramp(size: tuple[int, int], colors: list[str]) -> Image.Image:
    strip = Image.new("RGB", (len(colors), 1))
    for x, color in enumerate(colors):
        strip.paste(color, (x, 0, x + 1, 1))
    return strip.resize(size, Image.Resampling.BILINEAR)


@lru_cache(maxsize=2)
def stage_background(width: int, height: int, artwork: Path) -> Image.Image:
    """Draw soft light trails into the area between the heading and the stage."""
    canvas = _ramp((width, height), ["#eee8ff", "#f8e8fc", "#e1d4ff", "#bfabfa"])
    with Image.open(artwork) as stage:
        w = min(round(height * 2.3), round(width * .55))
        h = round(w * stage.height / stage.width)
        stage = stage.resize((w, h), Image.Resampling.LANCZOS)
        alpha = _ramp((w, 1), ["#000", "#777", "#fff"] + ["#fff"] * 9)
        canvas.paste(stage, (width - w, round((height - h) * .43)),
                     alpha.convert("L").resize((w, h)))
    # Draw on a separate, oversampled layer for clean curves at 100% scaling.
    span = width - int(w * .85)
    overlay = Image.new("RGBA", (span * 2, height * 2))
    draw = ImageDraw.Draw(overlay)
    x, y = overlay.size
    for offset in (0, .06, .12):
        draw.ellipse((x * .28, y * (.59 + offset), x * 1.37, y * (1.35 + offset)),
                     outline=(255, 255, 255, 158), width=max(2, y // 150))
    for fx, fy, r, color in (
        (.43, .34, .045, "#ffffff"), (.51, .78, .04, "#b29aef"),
        (.62, .23, .07, "#ffffff"), (.66, .16, .021, "#a58aec"),
        (.78, .52, .05, "#ffd384"), (.88, .25, .035, "#ffffff"),
        (.91, .84, .07, "#ffffff"), (.73, .89, .025, "#f98bb9"),
    ):
        cx, cy, s = x * fx, y * fy, r * y
        draw.polygon([(cx + a*s, cy + b*s) for a, b in (
            (0, -1), (.22, -.23), (.85, 0), (.22, .23),
            (0, 1), (-.22, .23), (-.85, 0), (-.22, -.23))], fill=color)
    overlay = overlay.resize((span, height), Image.Resampling.LANCZOS)
    canvas.paste(overlay, (0, 0), overlay)
    return canvas


def avatar_ring(size: int, width: int) -> Image.Image:
    side = size * 3
    ring = _ramp((side, side), ["#9a79f9", "#db95f9", "#ff9fc5"])
    mask = Image.new("L", ring.size)
    ImageDraw.Draw(mask).ellipse((0, 0, side - 1, side - 1), outline=255, width=width * 3)
    ring.putalpha(mask)
    return ring.resize((size, size), Image.Resampling.LANCZOS)


@lru_cache(maxsize=64)
def symbol(name: str, size: int, color: str) -> Image.Image:
    """Toolbar glyphs on a 24-unit grid, including keys missing in CJK fonts."""
    unit = 4
    image = Image.new("RGBA", (24 * unit, 24 * unit))
    draw = ImageDraw.Draw(image)

    def line(*points):
        draw.line([(x * unit, y * unit) for x, y in points], fill=color,
                  width=2 * unit, joint="curve")

    if name == "search":
        draw.ellipse((12, 12, 68, 68), outline=color, width=8)
        line((15, 15), (21, 21))
    elif name == "grid":
        for x in (3, 13):
            for y in (3, 13):
                draw.rounded_rectangle((4*x, 4*y, 4*x+30, 4*y+30), 6, fill=color)
    elif name == "list":
        for y in (5, 12, 19):
            line((3, y), (6, y))
            line((9, y), (21, y))
    elif name in ("refresh", "rotate"):
        draw.arc((14, 14, 82, 82), 35 if name == "refresh" else 90, 327, fill=color, width=8)
        line((14, 8), (20, 8), (20, 2))
        if name == "rotate":
            draw.rounded_rectangle((47, 47, 84, 84), 6, outline=color, width=7)
    elif name == "folder":
        line((2, 6), (2, 19), (22, 19), (22, 7), (12, 7), (10, 4), (2, 4), (2, 7))
        line((2, 10), (22, 10))
    elif name == "download":
        line((12, 2), (12, 15))
        line((7, 10), (12, 15), (17, 10))
        line((3, 15), (3, 20), (21, 20), (21, 15))
    elif name == "back":
        line((11, 4), (3, 12), (11, 20))
        line((3, 12), (21, 12))
    elif name == "spark":
        draw.polygon([(48, 0), (59, 36), (94, 48), (59, 60),
                      (48, 96), (37, 60), (2, 48), (37, 36)], fill=color)
    else:
        raise ValueError(name)
    return image.resize((size, size), Image.Resampling.LANCZOS)
