"""Build the Android launcher icons and in-app logo from a square PNG with transparency.

    python tools/make_android_icons.py 01-flat-chibi.png

Adaptive icons get a lavender background layer and the artwork scaled into the
central 72 of 108 dp, so faces and the banner survive circle and squircle masks.
"""

from __future__ import annotations

import sys
from pathlib import Path

from PIL import Image, ImageDraw

RES = Path(__file__).resolve().parent.parent / "android" / "app" / "src" / "main" / "res"
BACKGROUND = (205, 174, 251, 255)  # the artwork's lavender, #CDAEFB
DENSITIES = {"mdpi": 1, "hdpi": 1.5, "xhdpi": 2, "xxhdpi": 3, "xxxhdpi": 4}


def square(image: Image.Image) -> Image.Image:
    side = max(image.size)
    canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    canvas.paste(image, ((side - image.width) // 2, (side - image.height) // 2))
    return canvas


def fitted(art: Image.Image, side: int, content: int) -> Image.Image:
    """art scaled to content px, centred on a transparent side x side canvas."""
    canvas = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    scaled = art.resize((content, content), Image.Resampling.LANCZOS)
    offset = (side - content) // 2
    canvas.alpha_composite(scaled, (offset, offset))
    return canvas


def circle_icon(art: Image.Image, side: int) -> Image.Image:
    scale = 4
    mask = Image.new("L", (side * scale, side * scale), 0)
    ImageDraw.Draw(mask).ellipse((0, 0, side * scale - 1, side * scale - 1), fill=255)
    mask = mask.resize((side, side), Image.Resampling.LANCZOS)
    base = Image.new("RGBA", (side, side), BACKGROUND)
    base.alpha_composite(fitted(art, side, round(side * 0.78)))
    base.putalpha(mask)
    return base


def main() -> None:
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    with Image.open(sys.argv[1]) as source:
        art = square(source.convert("RGBA"))
    for density, factor in DENSITIES.items():
        folder = RES / f"mipmap-{density}"
        folder.mkdir(parents=True, exist_ok=True)
        legacy = round(48 * factor)
        fitted(art, legacy, round(legacy * 0.92)).save(folder / "ic_launcher.png", optimize=True)
        circle_icon(art, legacy).save(folder / "ic_launcher_round.png", optimize=True)
        foreground = round(108 * factor)
        fitted(art, foreground, round(72 * factor)).save(folder / "ic_launcher_foreground.png", optimize=True)
    anydpi = RES / "mipmap-anydpi-v26"
    anydpi.mkdir(parents=True, exist_ok=True)
    adaptive = """<?xml version="1.0" encoding="utf-8"?>
<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@color/ic_launcher_background" />
    <foreground android:drawable="@mipmap/ic_launcher_foreground" />
</adaptive-icon>
"""
    for name in ("ic_launcher.xml", "ic_launcher_round.xml"):
        (anydpi / name).write_text(adaptive, encoding="utf-8")
    logo = RES / "drawable-nodpi"
    logo.mkdir(parents=True, exist_ok=True)
    fitted(art, 144, 144).save(logo / "app_logo.png", optimize=True)
    print(RES)


if __name__ == "__main__":
    main()
