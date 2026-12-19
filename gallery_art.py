"""Scalable artwork for the Tk gallery. Coordinates are independent of Windows DPI."""

from __future__ import annotations

from functools import lru_cache
from pathlib import Path

from PIL import Image, ImageDraw, ImageFilter


def _ramp(size: tuple[int, int], colors: list[str]) -> Image.Image:
    strip = Image.new("RGB", (len(colors), 1))
    for x, color in enumerate(colors):
        strip.paste(color, (x, 0, x + 1, 1))
    return strip.resize(size, Image.Resampling.BILINEAR)


@lru_cache(maxsize=4)
def stage_background(width: int, height: int, artwork: Path, dark: bool = False) -> Image.Image:
    """Draw soft light trails into the area between the heading and the stage."""
    canvas = _ramp((width, height), ["#241e56", "#352a76", "#171f64", "#151545"]
                   if dark else ["#eee8ff", "#fbe4fa", "#d9caff", "#bfabfa"])
    with Image.open(artwork) as stage:
        w = min(round(height * (1.93 if dark else 2.14)), round(width * .55))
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
    for offset in (0, .055, .11, .165, .22):
        draw.ellipse((x * .27, y * (.58 + offset), x * 1.43, y * (1.73 + offset)),
                     outline=(208, 200, 255, 65) if dark else (255, 255, 255, 160),
                     width=max(2, y // 175))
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
    if dark:
        # A deterministic scattering of starlight, stable across redraws.
        for i in range(68):
            cx = (.32 + (i * 53 % 101) * .0066) * x
            cy = (i * i * 11 % 103) * y / 103
            r = (1 + i % 3) * y / 370
            draw.ellipse((cx-r, cy-r, cx+r, cy+r), fill=(210, 222, 255, 85 + i % 8 * 16))
    overlay = overlay.resize((span, height), Image.Resampling.LANCZOS)
    canvas.paste(overlay, (0, 0), overlay)
    return canvas


def preview_glow(image: Image.Image, size: tuple[int, int], base: str) -> Image.Image:
    """A low-resolution wash sampled from the card, fading to the frame at the edges."""
    swatch = image.resize((12, 16), Image.Resampling.BILINEAR).convert("RGB")
    swatch = swatch.filter(ImageFilter.GaussianBlur(2))
    shade = Image.new("RGB", swatch.size, base)
    mask = Image.new("L", swatch.size)
    ImageDraw.Draw(mask).ellipse((-2, 2, 13, 13), fill=60)
    glow = Image.composite(swatch, shade, mask.filter(ImageFilter.GaussianBlur(1.4)))
    return glow.resize(size, Image.Resampling.BILINEAR)


def avatar_ring(size: int, width: int, favorite: bool = False) -> Image.Image:
    side = size * 3
    ring = _ramp((side, side), ["#ff689f", "#ff9d98", "#ffcb78"]
                 if favorite else ["#9a79f9", "#db95f9", "#ff9fc5"])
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

    if name in ("heart", "loved"):
        points = [(12, 21), (4, 13), (2.5, 10.8), (2, 8), (2.8, 5.5), (5, 3.7),
                  (7.3, 3.5), (9.5, 4), (12, 6.5), (14.5, 4), (16.7, 3.5), (19, 3.7),
                  (21.2, 5.5), (22, 8), (21.5, 10.8), (20, 13), (12, 21)]
        if name == "loved":
            draw.polygon([(x*unit, y*unit) for x, y in points], fill=color)
        line(*points)
    elif name == "day":
        draw.ellipse((27, 27, 69, 69), outline=color, width=8)
        for x, y in ((0, 1), (1, 0), (.71, .71), (.71, -.71)):
            for d in (-1, 1):
                line((12+d*x*7.5, 12+d*y*7.5), (12+d*x*11, 12+d*y*11))
    elif name == "night":
        line((21, 14), (19, 18), (16, 20.3), (12, 21), (8, 20), (4.5, 17),
             (3, 13), (3.5, 9), (6, 5.5), (10, 3), (9.5, 7), (11, 11),
             (14, 13.5), (17, 14.5), (21, 14))
        draw.polygon([(70, 6), (75, 22), (89, 26), (75, 31),
                      (70, 46), (65, 31), (51, 26), (65, 22)], fill=color)
    elif name == "artists":
        draw.ellipse((19, 13, 48, 42), outline=color, width=7)
        draw.arc((1, 51, 65, 106), 180, 360, fill=color, width=8)
        draw.arc((45, 14, 74, 43), 265, 95, fill=color, width=7)
        draw.arc((30, 51, 93, 106), 264, 360, fill=color, width=8)
    elif name == "search":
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
    elif name == "stack":
        line((2, 8), (12, 3), (22, 8), (12, 13), (2, 8))
        for y in (12, 16):
            line((2, y), (12, y + 5), (22, y))
    elif name == "flip":
        draw.rounded_rectangle((25, 10, 71, 85), radius=8, outline=color, width=7)
        draw.arc((3, 27, 93, 73), -27, 208, fill=color, width=8)
        line((2, 16), (6, 18), (7, 14))
    elif name == "download":
        line((12, 2), (12, 15))
        line((7, 10), (12, 15), (17, 10))
        line((3, 15), (3, 20), (21, 20), (21, 15))
    elif name == "back":
        line((11, 4), (3, 12), (11, 20))
        line((3, 12), (21, 12))
    elif name in ("sound", "mute"):
        draw.polygon([(7, 34), (23, 34), (47, 14), (47, 82), (23, 62), (7, 62)], fill=color)
        if name == "sound":
            draw.arc((23, 19, 84, 77), -55, 55, fill=color, width=7)
            draw.arc((36, 33, 66, 63), -60, 60, fill=color, width=7)
        else:
            line((15, 9), (21, 15))
            line((15, 15), (21, 9))
    elif name == "spark":
        draw.polygon([(48, 0), (59, 36), (94, 48), (59, 60),
                      (48, 96), (37, 60), (2, 48), (37, 36)], fill=color)
    else:
        raise ValueError(name)
    return image.resize((size, size), Image.Resampling.LANCZOS)
