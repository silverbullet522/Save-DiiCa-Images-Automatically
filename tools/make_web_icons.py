"""Make the web app's icons from the app artwork.

    .venv\\Scripts\\python.exe tools\\make_web_icons.py

any-purpose icons keep the artwork's own rounded shape; the maskable and Apple icons sit on
the artwork's background colour, since launchers crop them and iOS shows transparency as black.
"""
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
SOURCE = ROOT / "01-flat-chibi.png"
OUTPUT = ROOT / "web" / "icons"


def background(art: Image.Image) -> tuple[int, int, int, int]:
    """The artwork's backdrop colour, sampled just inside its top edge."""
    width, height = art.size
    return art.getpixel((width // 2, round(height * 0.03)))


def resized(art: Image.Image, size: int) -> Image.Image:
    return art.resize((size, size), Image.Resampling.LANCZOS)


def on_background(art: Image.Image, size: int, content: float) -> Image.Image:
    canvas = Image.new("RGBA", (size, size), background(art))
    inner = round(size * content)
    canvas.alpha_composite(resized(art, inner), ((size - inner) // 2, (size - inner) // 2))
    return canvas


def main() -> None:
    art = Image.open(SOURCE).convert("RGBA")
    OUTPUT.mkdir(parents=True, exist_ok=True)
    for size in (192, 512):
        resized(art, size).save(OUTPUT / f"icon-{size}.png", optimize=True)
    # Maskable: the whole artwork inside the 80 % safe zone.
    on_background(art, 512, 0.8).save(OUTPUT / "maskable-512.png", optimize=True)
    on_background(art, 180, 1.0).convert("RGB").save(OUTPUT / "apple-touch-icon.png", optimize=True)
    print("icons written to", OUTPUT)


if __name__ == "__main__":
    main()
