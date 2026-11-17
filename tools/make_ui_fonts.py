"""Cut static Regular/Bold UI fonts from the Noto Sans CJK SC variable font.

GDI only exposes a privately loaded variable font's default instance (Thin),
so Tk needs static faces. Run once with fontTools installed:

    python -m pip install fonttools
    python tools/make_ui_fonts.py path/to/NotoSansCJKsc-VF.ttf
"""

from __future__ import annotations

import sys
from pathlib import Path

from fontTools.ttLib import TTFont
from fontTools.varLib.instancer import instantiateVariableFont

FAMILY = "Noto Sans CJK SC"
ASSETS = Path(__file__).resolve().parent.parent / "assets"
STYLES = {"Regular": 400, "Bold": 600}  # a semibold "bold" reads better at UI sizes


def make_instance(source: Path, style: str, weight: int) -> Path:
    font = TTFont(source)
    font = instantiateVariableFont(font, {"wght": weight})
    names = font["name"]
    version = names.getDebugName(5) or "Version 2"
    for name_id in (1, 2, 3, 4, 6, 16, 17, 21, 22, 25):
        names.removeNames(nameID=name_id)
    postscript = f"NotoSansCJKsc-{style}"
    for name_id, value in {
        1: FAMILY,
        2: style,
        3: f"{version};{postscript}",
        4: f"{FAMILY} {style}",
        6: postscript,
    }.items():
        names.setName(value, name_id, 3, 1, 0x409)
        names.setName(value, name_id, 1, 0, 0)
    os2 = font["OS/2"]
    os2.usWeightClass = weight
    os2.fsSelection = (os2.fsSelection & ~0b1100001) | (0x20 if style == "Bold" else 0x40)
    font["head"].macStyle = 1 if style == "Bold" else 0
    target = ASSETS / f"{postscript}.ttf"
    font.save(target)
    return target


def main() -> None:
    source = Path(sys.argv[1]) if len(sys.argv) > 1 else ASSETS / "NotoSansCJKsc-VF.ttf"
    for style, weight in STYLES.items():
        print(make_instance(source, style, weight))


if __name__ == "__main__":
    main()
