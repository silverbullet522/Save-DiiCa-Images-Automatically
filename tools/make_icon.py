"""Build assets/app.ico (all Windows icon sizes) from a square PNG with transparency.

    python tools/make_icon.py path/to/icon.png
"""

from __future__ import annotations

import sys
from pathlib import Path

from PIL import Image

SIZES = [(16, 16), (20, 20), (24, 24), (32, 32), (40, 40), (48, 48),
         (64, 64), (96, 96), (128, 128), (256, 256)]
TARGET = Path(__file__).resolve().parent.parent / "assets" / "app.ico"


def main() -> None:
    if len(sys.argv) != 2:
        raise SystemExit(__doc__)
    with Image.open(sys.argv[1]) as source:
        image = source.convert("RGBA")
    side = max(image.size)
    square = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    square.paste(image, ((side - image.width) // 2, (side - image.height) // 2))
    square.save(TARGET, format="ICO", sizes=SIZES)
    print(TARGET)


if __name__ == "__main__":
    main()
