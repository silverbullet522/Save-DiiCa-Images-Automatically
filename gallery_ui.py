"""Three-level desktop gallery for public DiiCa collections."""

from __future__ import annotations

import io
import math
import os
import queue
import re
import sqlite3
import sys
import threading
import tkinter as tk
import unicodedata
from collections import OrderedDict
from dataclasses import dataclass, field
from datetime import datetime
from pathlib import Path
from tkinter import filedialog, font as tkfont, messagebox

from PIL import Image, ImageDraw, ImageFilter, ImageOps, ImageTk, UnidentifiedImageError
from gallery_art import avatar_ring, preview_glow, stage_background, symbol
from gallery_motion import Animator, CardStage, ease_out, foil, motion_enabled
from gallery_preferences import Preferences, THEMES, preferences_path
from draw_log import DrawLog

from downloader import (
    SOURCES,
    Artist,
    Cancelled,
    Collection,
    Detail,
    DownloadError,
    Item,
    Source,
    download_collections,
    download_selected_items,
    get_detail_page,
    get_preview_bytes,
    list_artists,
    list_collections,
)

class Day:
    dark = False
    bg = "#f8f7fc"
    card = "#ffffff"
    tint = "#fcfbff"
    ink = "#29213f"
    muted = "#6c6681"
    accent = "#6842d9"
    accent_dark = "#4e28b6"
    accent_tint = "#eee9ff"
    soft_hover = "#e4dcff"
    heart = "#ce3466"
    blush = "#ffebf2"
    border = "#e8e4f3"
    outline = "#d6cfea"
    outline_hover = "#ab95ef"
    hover = "#f4f0ff"
    shadow_rgb = (57, 33, 105)
    track = "#e9e3f6"
    image_bg = "#eeeaf8"
    disabled_bg = "#f0edf7"
    disabled_fg = "#918ba5"
    alert_bg = "#fff4f6"
    alert_border = "#fbd4db"
    alert_dot = "#f83d53"
    scroll_thumb = "#d4cde9"
    scroll_thumb_active = "#ac97e9"


class Night:
    dark = True
    bg = "#111120"
    card = "#1e1e35"
    tint = "#19192e"
    ink = "#f8f5ff"
    muted = "#bcbad7"
    accent = "#c2afff"
    accent_dark = "#dfd5ff"
    accent_tint = "#373256"
    soft_hover = "#4a3f72"
    heart = "#ff91b5"
    blush = "#4e2945"
    border = "#333350"
    outline = "#504d72"
    outline_hover = "#a38ee4"
    hover = "#2c2c4a"
    shadow_rgb = (0, 0, 14)
    track = "#423d60"
    image_bg = "#2c2b49"
    disabled_bg = "#2b2b42"
    disabled_fg = "#908eaf"
    alert_bg = "#402139"
    alert_border = "#7e4254"
    alert_dot = "#ffa9bc"
    scroll_thumb = "#434263"
    scroll_thumb_active = "#9383cd"


colors = Day
WHITE = "#ffffff"
PRIMARY = "#6842d9"
PINK = "#ff92bd"
PINK_LINE = "#f370aa"
PROGRESS = "#9262f3"
NIGHT = "#171326"
NIGHT_TEXT = "#d8d1ef"
NIGHT_BUTTON = "#312a48"
NIGHT_BUTTON_HOVER = "#493a6a"
NIGHT_DISABLED = "#211c33"
NIGHT_DISABLED_FG = "#867b9e"
FONT_FAMILY = "Noto Sans CJK SC"
FONT_FILES = ("NotoSansCJKsc-Regular.ttf", "NotoSansCJKsc-Bold.ttf")
ICON_FILE = "app.ico"
APP_ID = "DiiCa.GalleryDownloader"

PEYTON_ID = "qR6FpI2MuESuYgcuyjQlfn5Bjlw2"
COVER_RATIO = 818 / 1440
CARD_RATIO = 250 / 159
SMALL_CARD_WIDTH = 159  # smallUri card fronts are 159 px wide

# Layout in logical (96 DPI) pixels; px() converts to device pixels.
GUTTER = 32
MAX_CONTENT = 1680
GAP = 20
# Room around each card body for its soft shadow; the grid bleeds into the
# gutter by SHADOW_X so card edges still line up with headings.
SHADOW_X = 10
SHADOW_TOP = 6
SHADOW_BOTTOM = 14
RADIUS = 17
TILE_MIN = {"artists": 150, "packs": 320, "detail": 164}
TILE_MAX_COLUMNS = {"artists": 8, "packs": 5, "detail": 8}

UI_SCALE = 1.0


def px(value: float) -> int:
    return round(value * UI_SCALE)


def hairline() -> int:
    return max(1, round(UI_SCALE))


def ui_font(size: int, bold: bool = False) -> tuple[str, int, str]:
    return FONT_FAMILY, size, "bold" if bold else "normal"


_FONTS: dict[tuple[int, bool], tkfont.Font] = {}


def measure_font(size: int, bold: bool = False) -> tkfont.Font:
    key = size, bold
    if key not in _FONTS:
        _FONTS[key] = tkfont.Font(family=FONT_FAMILY, size=size,
                                  weight="bold" if bold else "normal")
    return _FONTS[key]


def linespace(size: int, bold: bool = False) -> int:
    return measure_font(size, bold).metrics("linespace")


def label(parent: tk.Widget, text: str = "", size: int = 10, bold: bool = False,
          fg: str | None = None, bg: str | None = None, **options) -> tk.Label:
    """A padding-free label so text aligns exactly with cards and images."""
    return tk.Label(parent, text=text, font=ui_font(size, bold), fg=fg or colors.ink,
                    bg=bg or parent.cget("bg"), bd=0, padx=0, pady=0,
                    highlightthickness=0, **options)


def enable_high_dpi() -> None:
    """Prevent Windows from bitmap scaling the entire Tk window."""
    if sys.platform != "win32":
        return
    import ctypes

    user32 = ctypes.windll.user32
    try:
        user32.SetProcessDpiAwarenessContext.argtypes = [ctypes.c_void_p]
        user32.SetProcessDpiAwarenessContext.restype = ctypes.c_bool
        if user32.SetProcessDpiAwarenessContext(ctypes.c_void_p(-4)):
            return
    except (AttributeError, OSError):
        pass
    try:
        if ctypes.windll.shcore.SetProcessDpiAwareness(2) == 0:
            return
    except (AttributeError, OSError):
        pass
    try:
        user32.SetProcessDPIAware()
    except (AttributeError, OSError):
        pass


def asset_path(name: str) -> Path:
    """A bundled asset, inside the PyInstaller archive when frozen."""
    return Path(getattr(sys, "_MEIPASS", Path(__file__).resolve().parent)) / "assets" / name


def load_bundled_font() -> None:
    """Register the bundled fonts privately so no system installation is needed."""
    if sys.platform == "win32":
        import ctypes

        gdi32 = ctypes.windll.gdi32
        gdi32.AddFontResourceExW.argtypes = [ctypes.c_wchar_p, ctypes.c_uint, ctypes.c_void_p]
        gdi32.AddFontResourceExW.restype = ctypes.c_int
        for name in FONT_FILES:
            path = asset_path(name)
            if path.is_file():
                gdi32.AddFontResourceExW(str(path), 0x10, None)  # FR_PRIVATE


def set_app_id() -> None:
    """Give the taskbar our own identity so it shows the app icon, not Python's."""
    if sys.platform != "win32":
        return
    try:
        import ctypes

        ctypes.windll.shell32.SetCurrentProcessExplicitAppUserModelID(APP_ID)
    except (AttributeError, OSError):
        pass


def load_logo(size: int) -> ImageTk.PhotoImage | None:
    """The app icon at size x size for the top bar, or None when it is unavailable."""
    try:
        with Image.open(asset_path(ICON_FILE)) as icon:
            icon.size = max(icon.info.get("sizes") or {icon.size})
            image = icon.convert("RGBA")
    except (OSError, ValueError):
        return None
    return ImageTk.PhotoImage(image.resize((size, size), Image.Resampling.LANCZOS))


def apply_app_icon(root: tk.Tk) -> None:
    """Use the bundled icon for the main window and every later window."""
    path = asset_path(ICON_FILE)
    if path.is_file():
        try:
            root.iconbitmap(default=str(path))
        except tk.TclError:
            pass


def use_dark_title_bar(window: tk.Toplevel) -> None:
    if sys.platform != "win32":
        return
    try:
        import ctypes

        window.update_idletasks()
        hwnd = ctypes.windll.user32.GetParent(window.winfo_id())
        enabled = ctypes.c_int(1)
        ctypes.windll.dwmapi.DwmSetWindowAttribute(
            hwnd, 20, ctypes.byref(enabled), ctypes.sizeof(enabled))  # DWMWA_USE_IMMERSIVE_DARK_MODE
    except (AttributeError, OSError):
        pass


def colorref(color: str) -> int:
    """A "#rrggbb" colour as a Win32 COLORREF (0x00BBGGRR)."""
    red, green, blue = (int(color[index:index + 2], 16) for index in (1, 3, 5))
    return blue << 16 | green << 8 | red


def set_title_bar_colors(window: tk.Misc, caption: str, text: str) -> None:
    """Blend the Windows 11 title bar into the window; older systems ignore it."""
    if sys.platform != "win32":
        return
    try:
        import ctypes

        window.update_idletasks()
        hwnd = ctypes.windll.user32.GetParent(window.winfo_id())
        for attribute, color in ((35, caption), (36, text)):  # DWMWA_CAPTION/TEXT_COLOR
            value = ctypes.c_uint(colorref(color))
            ctypes.windll.dwmapi.DwmSetWindowAttribute(
                hwnd, attribute, ctypes.byref(value), ctypes.sizeof(value))
    except (AttributeError, OSError):
        pass


def thumb_span(first: float, last: float, length: int,
               min_length: int) -> tuple[int, int] | None:
    """Scrollbar thumb (top, bottom) in pixels, or None when everything is visible."""
    visible = last - first
    if visible >= 1 or length <= 0:
        return None
    size = min(length, max(min_length, round(visible * length)))
    top = round(first / (1 - visible) * (length - size))
    top = max(0, min(length - size, top))
    return top, top + size


ZOOM_STEP = 1.25       # zoom buttons and +/- keys
WHEEL_STEP = 1.15      # one mouse-wheel notch
ZOOM_MAX = 4.0
ZOOM_PRESETS = (0.5, 1.0, 2.0, 4.0)


def fit_zoom(image_size: tuple[int, int], view_size: tuple[int, int]) -> float:
    """The scale that shows the whole image inside the view."""
    return max(1e-3, min(view_size[0] / image_size[0], view_size[1] / image_size[1]))


def zoom_limits(fit: float) -> tuple[float, float]:
    """Zoom range: down to half of fit (at most 50%), up to 400% or twice the fit."""
    return min(fit, 1.0) / 2, max(ZOOM_MAX, fit * 2)


def clamp_view(offset: tuple[float, float], display: tuple[float, float],
               view: tuple[float, float]) -> tuple[float, float]:
    """Image top-left in the view: centred on an axis it fits, otherwise kept covering the view."""
    def axis(origin: float, length: float, room: float) -> float:
        return (room - length) / 2 if length <= room else min(0.0, max(room - length, origin))
    return axis(offset[0], display[0], view[0]), axis(offset[1], display[1], view[1])


def zoom_at(offset: tuple[float, float], old: float, new: float,
            anchor: tuple[float, float]) -> tuple[float, float]:
    """New image top-left that keeps the image point under anchor in place."""
    ratio = new / old
    return (anchor[0] - (anchor[0] - offset[0]) * ratio,
            anchor[1] - (anchor[1] - offset[1]) * ratio)


def slider_position(zoom: float, low: float, high: float) -> float:
    """Zoom as a 0-1 slider position on a logarithmic scale."""
    if high <= low:
        return 0.0
    return max(0.0, min(1.0, math.log(zoom / low) / math.log(high / low)))


def slider_zoom(position: float, low: float, high: float) -> float:
    return low * (high / low) ** max(0.0, min(1.0, position))


def preview_uris(item: Item, back: bool) -> tuple[str | None, list[str]]:
    """Full-resolution image for the preview, and smaller cached versions to show meanwhile."""
    if back:
        full, smaller = item.back_uri or item.back_medium_uri, [item.back_medium_uri, item.back_small_uri]
    else:
        full, smaller = item.uri or item.medium_uri, [item.medium_uri, item.small_uri]
    return full, [uri for uri in smaller if uri and uri != full]


def configure_ui_font(root: tk.Tk) -> None:
    for name in ("TkDefaultFont", "TkTextFont", "TkMenuFont", "TkHeadingFont",
                 "TkCaptionFont", "TkSmallCaptionFont", "TkTooltipFont"):
        try:
            tkfont.nametofont(name, root=root).configure(family=FONT_FAMILY, size=10)
        except tk.TclError:
            pass


def default_output_dir() -> Path:
    pictures = Path.home() / "Pictures"
    if os.name == "nt":
        try:
            import winreg

            with winreg.OpenKey(
                winreg.HKEY_CURRENT_USER,
                r"Software\Microsoft\Windows\CurrentVersion\Explorer\User Shell Folders",
            ) as key:
                location, _ = winreg.QueryValueEx(key, "My Pictures")
            pictures = Path(os.path.expandvars(location))
        except (OSError, ValueError):
            pass
    return pictures / "DiiCa Images"


def format_public_date(timestamp_ms: int | None) -> str:
    if timestamp_ms is None:
        return "—"
    try:
        return datetime.fromtimestamp(timestamp_ms / 1000).strftime("%Y-%m-%d %H:%M")
    except (OverflowError, OSError, ValueError):
        return "—"


NO_LINE_START = set("、。，．,.:;!?！？)]}）］｝】」』〕〉》〗’”・ー～〜…‥々"
                    "ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮヵヶ")
NO_LINE_END = set("([{（［｛【「『〔〈《〖‘“")


def compact_title(text: str, font: tkfont.Font, width: int,
                  max_lines: int = 3) -> str:
    """Fit long gallery titles while keeping the full text in detail/preview.

    Words stay together, and closing punctuation never starts a line nor an
    opening bracket ends one, so mixed Chinese/Japanese/English wraps naturally.
    """
    tokens: list[str] = []
    for part in re.findall(r"\s+|[A-Za-z0-9]+(?:[’'._+-][A-Za-z0-9]+)*|.",
                           " ".join(text.split())):
        too_wide = not part.isspace() and len(part) > 1 and font.measure(part) > width
        tokens.extend(part if too_wide else [part])
    lines: list[list[str]] = [[]]
    def fits(parts: list[str]) -> bool:
        return font.measure("".join(parts)) <= width
    def ellipsize() -> str:
        last = "".join(lines[-1]).rstrip()
        while last and font.measure(last + "…") > width:
            last = last[:-1]
        return "\n".join(["".join(line).rstrip() for line in lines[:-1]] + [last + "…"])

    pending_space = False
    for token in tokens:
        if token.isspace():
            pending_space = bool(lines[-1])
            continue
        line = lines[-1]
        candidate = line + ([" "] if pending_space and line else []) + [token]
        pending_space = False
        if not line or fits(candidate):
            line[:] = candidate
            continue
        if len(lines) >= max_lines:
            return ellipsize()
        kept, carry = line[:], [token]
        def take() -> None:
            carry.insert(0, kept.pop())
            while kept and kept[-1] == " ":
                kept.pop()
        if token in NO_LINE_START:
            take()
        while kept and kept[-1] in NO_LINE_END:
            take()
        if kept and fits(carry):
            line[:] = kept
        else:
            carry = [token]
        lines.append(carry)
    return "\n".join("".join(line).rstrip() for line in lines)


def fit_text(text: str, font: tkfont.Font, width: int) -> str:
    """Single-line text with a trailing ellipsis when it would be clipped."""
    text = " ".join(text.split())
    if font.measure(text) <= width:
        return text
    low, high = 0, len(text)
    while low < high:
        middle = (low + high + 1) // 2
        if font.measure(text[:middle].rstrip() + "…") <= width:
            low = middle
        else:
            high = middle - 1
    return text[:low].rstrip() + "…"


def fit_path(path: str, font: tkfont.Font, width: int) -> str:
    """Keep the drive and the most specific folders of a long path."""
    if font.measure(path) <= width:
        return path
    anchor = Path(path).anchor or path[:1]
    low, high = 0, len(path) - len(anchor)
    while low < high:
        middle = (low + high + 1) // 2
        if font.measure(anchor + "…" + path[-middle:]) <= width:
            low = middle
        else:
            high = middle - 1
    return anchor + "…" + (path[-low:] if low else "")


def decode_preview_image(content: bytes, size: tuple[int, int] = (278, 290),
                         circle: bool = False, allow_upscale: bool = False) -> Image.Image:
    with Image.open(io.BytesIO(content)) as opened:
        opened.load()
        image = ImageOps.exif_transpose(opened).convert("RGBA" if circle else "RGB")
    if circle:
        image = ImageOps.fit(image, size, method=Image.Resampling.LANCZOS)
        mask = Image.new("L", size, 0)
        ImageDraw.Draw(mask).ellipse((0, 0, size[0] - 1, size[1] - 1), fill=255)
        image.putalpha(mask)
        return image
    if allow_upscale:
        ratio = min(size[0] / image.width, size[1] / image.height)
        image = image.resize((max(1, round(image.width * ratio)),
                              max(1, round(image.height * ratio))),
                             Image.Resampling.LANCZOS)
    else:
        image.thumbnail(size, Image.Resampling.LANCZOS)
    return image


def round_corners(image: Image.Image, radius: int) -> Image.Image:
    scale = 3
    mask = Image.new("L", (image.width * scale, image.height * scale), 0)
    ImageDraw.Draw(mask).rounded_rectangle(
        (0, 0, image.width * scale - 1, image.height * scale - 1),
        radius=radius * scale, fill=255)
    image = image.convert("RGBA")
    image.putalpha(mask.resize(image.size, Image.Resampling.LANCZOS))
    return image


_SHAPES: OrderedDict[tuple, ImageTk.PhotoImage] = OrderedDict()


def shape_photo(width: int, height: int, radius: int, fill: str,
                circle: bool = False, outline: str | None = None) -> ImageTk.PhotoImage:
    """An antialiased rounded rectangle or circle; callers keep a reference."""
    key = width, height, radius, fill, circle, outline
    if key in _SHAPES:
        _SHAPES.move_to_end(key)
        return _SHAPES[key]
    scale = 3
    image = Image.new("RGBA", (width * scale, height * scale), (0, 0, 0, 0))
    box = (0, 0, width * scale - 1, height * scale - 1)
    line = hairline() * scale if outline else 0
    if circle:
        ImageDraw.Draw(image).ellipse(box, fill=fill, outline=outline, width=line)
    else:
        ImageDraw.Draw(image).rounded_rectangle(box, radius=radius * scale, fill=fill,
                                                outline=outline, width=line)
    photo = ImageTk.PhotoImage(image.resize((width, height), Image.Resampling.LANCZOS))
    _SHAPES[key] = photo
    while len(_SHAPES) > 160:
        _SHAPES.popitem(last=False)
    return photo


KIND_LABELS = {"video": "视频", "audio": "音频"}
RARITY_ORDER = ("リミテッド", "Limited", "ウルトラレア", "Ultra Rare", "スーパーレア",
                "Super Rare", "レア", "Rare", "ノーマル", "Normal")


def order_rarities(names) -> list[str]:
    """Distinct rarity names, rarest first; unknown names keep their first-seen order."""
    seen = list(dict.fromkeys(name for name in names if name))
    return ([name for name in RARITY_ORDER if name in seen]
            + [name for name in seen if name not in RARITY_ORDER])


def item_matches(item: Item, kind: str | None, rarity: str | None) -> bool:
    return (kind is None or item.kind == kind) and (rarity is None or item.rarity == rarity)


@dataclass(frozen=True)
class ArtistRecord:
    key: str
    source: Source
    id: str
    name: str
    avatar_uri: str | None


def order_artists(artists: list[Artist]) -> list[ArtistRecord]:
    """One record per artist; ペイトン尚未, LIELLA and LIYUU lead, the rest by name."""
    records: dict[str, ArtistRecord] = {}
    for artist in artists:
        name = artist.source.name
        display = "LIELLA" if name == "Liella" else "LIYUU" if name == "Liyuu" else artist.name
        key = f"{name}:{artist.id}"
        records.setdefault(key, ArtistRecord(key, artist.source, artist.id, display,
                                             artist.avatar_uri))
    def sort_key(artist: ArtistRecord) -> tuple[int, str]:
        if artist.source.name == "DiiCa" and artist.id == PEYTON_ID:
            return (0, "")
        if artist.source.name == "Liella":
            return (1, "")
        if artist.source.name == "Liyuu":
            return (2, "")
        return (3, artist.name.casefold())
    return sorted(records.values(), key=sort_key)


def sort_packs(packs: list[Collection]) -> tuple[Collection, ...]:
    """Newest public date first; undated packs last."""
    return tuple(sorted(packs, key=lambda c: (
        c.published_at_ms is None, -(c.published_at_ms or 0), c.title.casefold(), c.id)))


def search_artists(artists: list[ArtistRecord], query: str) -> list[ArtistRecord]:
    """Match Japanese and Latin display names, including half-width kana."""
    def key(text: str) -> str:
        return "".join(unicodedata.normalize("NFKC", text).lower().split())
    term = key(query)
    return [artist for artist in artists if term in key(artist.name)] if term else artists


@dataclass
class PackList:
    """An artist's packs, read when the artist is first opened."""
    packs: tuple[Collection, ...] | None = None
    loading: bool = False
    error: str | None = None


@dataclass
class DetailState:
    header: Detail | None = None
    items: OrderedDict[str, Item] = field(default_factory=OrderedDict)
    cursor: str | None = None
    seen_cursors: set[str] = field(default_factory=set)
    complete: bool = False
    loading: bool = False
    error: str | None = None
    request_id: int = 0


PREVIEW_LOADED = object()


@dataclass
class ImageSlot:
    label: tk.Label
    owner: tk.Widget
    uri: str | None
    size: tuple[int, int]
    circle: bool = False
    on_click: object | None = None
    photo: object | None = None  # the shown PhotoImage, or PREVIEW_LOADED
    radius: int = 0
    tile: tk.Canvas | None = None


class PackFan:
    """A shortcut to the newest packs, reusing thumbnails already loaded by the grid."""

    def __init__(self, band, packs, motion, open_pack, center):
        self.band = band
        self.center = center
        self.motion = motion
        self.spread = 0.
        self.expanded = False
        self.photos = {}
        self.covers = {}
        # Create the drawing order up front so a slow request cannot cover the newest pack.
        for index in reversed(range(min(3, len(packs)))):
            pack = packs[index]
            card = band.create_image(*center)
            self.covers[pack.id] = (card, (0, -1, 1)[index])
            band.tag_bind(card, "<Button-1>", lambda _, p=pack: open_pack(p))
            band.tag_bind(card, "<Enter>", lambda _: band.configure(cursor="hand2"))
            band.tag_bind(card, "<Leave>", lambda _: band.configure(cursor=""))
        band.bind("<Motion>", lambda event: self.expand(
            abs(event.x - center[0]) < px(144) and abs(event.y - center[1]) < px(54)))
        band.bind("<Leave>", lambda _: self.expand(False))

    def show(self, pack_id, image):
        if pack_id not in self.covers:
            return
        card, direction = self.covers[pack_id]
        width = px(118)
        cover = ImageOps.fit(image.convert("RGB"), (width, round(width * COVER_RATIO)))
        cover = ImageOps.expand(cover, px(2), "#e1d6ff")
        cover = round_corners(cover, px(7)).rotate(-direction * 10, Image.Resampling.BICUBIC, expand=True)
        self.photos[card] = ImageTk.PhotoImage(cover)
        self.band.itemconfigure(card, image=self.photos[card])
        if len(self.photos) == 1:
            self._animate(1., 420)

    def expand(self, active):
        if active != self.expanded and self.photos:
            self.expanded = active
            self._animate(1.75 if active else 1., 260)

    def _animate(self, target, duration):
        start = self.spread
        def arrange(t):
            self.spread = start + (target - start) * ease_out(t)
            cx, cy = self.center
            for card, direction in self.covers.values():
                lift = 4 if direction else -3 * self.spread
                self.band.coords(card, cx + px(40 * self.spread * direction), cy + px(lift))
        self.motion.play(self, duration, arrange)


class RoundedButton(tk.Canvas):
    """A DPI-sharp rounded control with the small Button API used by the gallery."""

    @staticmethod
    def variants():
        # Fill, text, hovered fill and text, outline and hovered outline.
        return {
            "primary": (PRIMARY, WHITE, "#502ab7", WHITE, None, None),
            "gold": ("#ffdc90", "#402046", "#ffebbb", "#402046", None, None),
            "soft": (colors.accent_tint, colors.accent_dark, colors.soft_hover, colors.accent_dark, None, None),
            "secondary": (colors.card, colors.ink, colors.hover, colors.ink, colors.outline, colors.outline_hover),
            "favorite": (colors.blush, colors.heart, colors.blush, colors.heart, None, colors.heart),
            "ghost": (None, colors.ink, colors.hover, colors.ink, None, None),
            "link": (None, colors.accent, colors.accent_tint, colors.accent_dark, None, None),
            "night": (NIGHT_BUTTON, WHITE, NIGHT_BUTTON_HOVER, WHITE, None, None),
        }

    def __init__(self, parent: tk.Widget, text: str, command,
                 primary: bool = False, variant: str | None = None,
                 small: bool = False, min_width: int = 0, icon: str | None = None) -> None:
        self._icon = icon
        self._icon_size = px(16 if small else 18)
        self._min_width = min_width
        self._font = measure_font(9 if small else 10, bold=True)
        self._pad_x = px(12 if small else 16)
        self._pad_y = px(5 if small else 7)
        self._text = text
        self._command = command
        self._set_variant(variant or ("primary" if primary else "secondary"))
        self._state = "normal"
        self._hovered = False
        self._photo: ImageTk.PhotoImage | None = None
        super().__init__(parent, width=1, height=1,
                         bg=parent.cget("bg"), bd=0, highlightthickness=0,
                         takefocus=1, cursor="hand2")
        self._render()
        self.bind("<Enter>", self._enter)
        self.bind("<Leave>", self._leave)
        self.bind("<FocusIn>", lambda _event: self._render())
        self.bind("<FocusOut>", lambda _event: self._render())
        self.bind("<Button-1>", self._invoke)
        self.bind("<Return>", self._invoke)
        self.bind("<space>", self._invoke)

    @staticmethod
    def height_for(small: bool = False) -> int:
        return linespace(9 if small else 10, True) + 2 * px(5 if small else 7)

    def _set_variant(self, variant: str) -> None:
        self._variant = variant
        (self._fill, self._foreground, self._hover_fill, self._hover_foreground,
         self._outline, self._hover_outline) = self.variants()[variant]

    def _render(self) -> None:
        lead = self._icon_size + px(7) if self._icon else 0
        content = self._font.measure(self._text) + lead
        width = max(px(56), self._min_width, content + 2 * self._pad_x)
        height = self._font.metrics("linespace") + 2 * self._pad_y
        super().configure(width=width, height=height,
                          cursor="hand2" if self._state == "normal" else "arrow")
        if self._state == "disabled":
            if self._variant == "night":
                fill, foreground, outline = NIGHT_DISABLED, NIGHT_DISABLED_FG, None
            elif self._outline:
                fill, foreground, outline = colors.card, colors.disabled_fg, colors.border
            elif self._fill is None:
                fill, foreground, outline = None, colors.disabled_fg, None
            else:
                fill, foreground, outline = colors.disabled_bg, colors.disabled_fg, None
        elif self._hovered:
            fill, foreground, outline = (self._hover_fill, self._hover_foreground,
                                         self._hover_outline)
        else:
            fill, foreground, outline = self._fill, self._foreground, self._outline
        self.delete("all")
        if self.focus_get() is self and self._state == "normal":
            outline = PINK if self._variant in ("primary", "night") else colors.accent
            fill = fill or colors.hover
        if fill:
            self._photo = shape_photo(width, height, px(11), fill, outline=outline)
            self.create_image(0, 0, image=self._photo, anchor="nw")
        if self._icon:
            glyph = self._icon, self._icon_size, foreground
            if getattr(self, "_glyph_key", None) != glyph:
                self._glyph = ImageTk.PhotoImage(symbol(*glyph))
                self._glyph_key = glyph
            self.create_image((width - content) // 2, height // 2, image=self._glyph, anchor="w")
        self.create_text((width + lead) // 2, height // 2, text=self._text,
                         font=self._font, fill=foreground, anchor="center")

    def configure(self, cnf=None, **kwargs):
        if isinstance(cnf, dict):
            kwargs = {**cnf, **kwargs}
        elif cnf is not None:
            return super().configure(cnf, **kwargs)
        if not kwargs:
            return super().configure()
        custom = {key: kwargs.pop(key) for key in
                  ("text", "state", "variant", "bg", "fg", "icon",
                   "activebackground", "activeforeground")
                  if key in kwargs}
        if kwargs:
            super().configure(**kwargs)
        if "variant" in custom:
            self._set_variant(custom["variant"])
        if "text" in custom:
            self._text = custom["text"]
        if "icon" in custom:
            self._icon = custom["icon"]
        if "state" in custom:
            self._state = custom["state"]
        if "bg" in custom:
            self._fill = custom["bg"]
        if "fg" in custom:
            self._foreground = custom["fg"]
        if "activebackground" in custom:
            self._hover_fill = custom["activebackground"]
        if "activeforeground" in custom:
            self._hover_foreground = custom["activeforeground"]
        if custom:
            self._render()

    config = configure

    def _enter(self, _event) -> None:
        self._hovered = True
        self._render()

    def _leave(self, _event) -> None:
        self._hovered = False
        self._render()

    def _invoke(self, _event) -> None:
        if self._state == "normal":
            self.focus_set()
            self._command()


class ProgressBar(tk.Canvas):
    """A thin rounded progress track with the Progressbar ``value`` option."""

    def __init__(self, parent: tk.Widget, width: int, height: int) -> None:
        super().__init__(parent, width=width, height=height, bg=parent.cget("bg"),
                         bd=0, highlightthickness=0)
        self._size = width, height
        self._value = 0.0
        self._photos: tuple[ImageTk.PhotoImage, ...] = ()
        self._render()

    def _render(self) -> None:
        width, height = self._size
        trough = shape_photo(width, height, height // 2, colors.track)
        photos = [trough]
        self.delete("all")
        self.create_image(0, 0, image=trough, anchor="nw")
        filled = round(width * self._value / 100)
        if filled > 0:
            bar = shape_photo(max(height, filled), height, height // 2, PROGRESS)
            photos.append(bar)
            self.create_image(0, 0, image=bar, anchor="nw")
        self._photos = tuple(photos)

    def configure(self, cnf=None, **kwargs):
        if isinstance(cnf, dict):
            kwargs, cnf = {**cnf, **kwargs}, None
        if cnf is not None or not kwargs:
            return super().configure(cnf, **kwargs)
        if "value" in kwargs:
            self._value = max(0.0, min(100.0, float(kwargs.pop("value"))))
            self._render()
        if kwargs:
            super().configure(**kwargs)

    config = configure

    def cget(self, key: str):
        return self._value if key == "value" else super().cget(key)


class ThinScrollbar(tk.Canvas):
    """A slim rounded scrollbar; the thumb widens while hovered or dragged."""

    def __init__(self, parent: tk.Widget, command) -> None:
        super().__init__(parent, width=px(12), bg=parent.cget("bg"), bd=0,
                         highlightthickness=0)
        self._command = command
        self._span = 0.0, 1.0
        self._hovered = False
        self._grip: int | None = None
        self._photo: ImageTk.PhotoImage | None = None
        self.bind("<Configure>", lambda _event: self._render())
        self.bind("<Enter>", lambda _event: self._hover(True))
        self.bind("<Leave>", lambda _event: self._hover(False))
        self.bind("<ButtonPress-1>", self._press)
        self.bind("<B1-Motion>", self._drag)
        self.bind("<ButtonRelease-1>", self._release)

    def set(self, first, last) -> None:
        self._span = float(first), float(last)
        self._render()

    def _track(self) -> tuple[int, int, tuple[int, int] | None]:
        pad = px(4)
        length = self.winfo_height() - 2 * pad
        return pad, length, thumb_span(*self._span, length, px(36))

    def _render(self) -> None:
        self.delete("all")
        pad, _length, span = self._track()
        if span is None:
            return
        active = self._hovered or self._grip is not None
        width = px(8) if active else px(6)
        self._photo = shape_photo(width, span[1] - span[0], width // 2,
                                  colors.scroll_thumb_active if active else colors.scroll_thumb)
        self.create_image((int(self.cget("width")) - width) // 2, pad + span[0],
                          image=self._photo, anchor="nw")

    def _hover(self, hovered: bool) -> None:
        self._hovered = hovered
        self._render()

    def _press(self, event) -> None:
        pad, _length, span = self._track()
        if span is None:
            return
        y = event.y - pad
        if span[0] <= y <= span[1]:
            self._grip = y - span[0]
            self._render()
        else:
            self._command("scroll", -1 if y < span[0] else 1, "pages")

    def _drag(self, event) -> None:
        pad, length, span = self._track()
        if self._grip is None or span is None:
            return
        visible = self._span[1] - self._span[0]
        room = max(1, length - (span[1] - span[0]))
        top = event.y - pad - self._grip
        self._command("moveto", max(0.0, min(1 - visible, top / room * (1 - visible))))

    def _release(self, _event) -> None:
        self._grip = None
        self._render()


class CheckToggle(tk.Canvas):
    """A round selection checkbox: an outline when off, pink with a tick when on."""

    _photos: dict[tuple[int, str], ImageTk.PhotoImage] = {}

    def __init__(self, parent: tk.Widget, selected: bool, command) -> None:
        self._size = px(26)
        super().__init__(parent, width=self._size, height=self._size, bg=parent.cget("bg"),
                         bd=0, highlightthickness=0, takefocus=1, cursor="hand2")
        self._selected = selected
        self._hovered = False
        self._command = command
        self._underlay = self.create_image(0, 0, anchor="nw")
        self._item = self.create_image(0, 0, anchor="nw")
        self._render()
        self.bind("<Enter>", lambda _event: self._hover(True))
        self.bind("<Leave>", lambda _event: self._hover(False))
        self.bind("<FocusIn>", lambda _event: self._hover(True))
        self.bind("<FocusOut>", lambda _event: self._hover(False))
        for sequence in ("<Button-1>", "<Return>", "<space>"):
            self.bind(sequence, self._invoke)

    def set(self, selected: bool) -> None:
        self._selected = selected
        self._render()

    def overlay(self, picture: tk.Label, inset: int) -> None:
        """Match the image behind this round control on an opaque Tk canvas."""
        picture._check = self
        self._inset = inset
        self.configure(bg=colors.image_bg)
        self.place(relx=1, x=-inset, y=inset, anchor="ne")

    def show_background(self, image: Image.Image, size: tuple[int, int]) -> None:
        x = size[0] - self._inset - self._size - (size[0] - image.width) // 2
        y = self._inset - (size[1] - image.height) // 2
        patch = Image.new("RGB", (self._size, self._size), colors.card)
        patch.paste(image, (-x, -y))
        self._patch = ImageTk.PhotoImage(patch)
        self.itemconfigure(self._underlay, image=self._patch)

    def _hover(self, hovered: bool) -> None:
        self._hovered = hovered
        self._render()

    def _invoke(self, _event=None) -> None:
        self.focus_set()
        self._command()

    def _render(self) -> None:
        state = "on" if self._selected else "hover" if self._hovered else "off"
        key = self._size, state
        if key not in self._photos:
            self._photos[key] = self._draw(state)
        self.itemconfigure(self._item, image=self._photos[key])

    def pop(self, t: float) -> None:
        if t >= 1:
            self._render()
            return
        # Compress the seal, overshoot slightly and settle on the cached tick.
        factor = 1 - .36 * math.cos(2.5 * math.pi * t) * (1 - t) ** 2
        self._pop = self._draw("on", factor)
        self.itemconfigure(self._item, image=self._pop)

    def _draw(self, state: str, factor: float = 1.0) -> ImageTk.PhotoImage:
        scale = 4
        size = self._size * scale
        inset = max(0, round(size / 2 - (size / 2 - px(2) * scale) * factor))
        line = max(1, round(1.5 * UI_SCALE)) * scale
        image = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        draw = ImageDraw.Draw(image)
        box = (inset, inset, size - inset - 1, size - inset - 1)
        if state == "on":
            draw.ellipse(box, fill=PINK, outline=WHITE, width=scale)
            center, radius = size / 2, (size - 2 * inset) / 2
            draw.line([(center - radius * 0.42, center + radius * 0.02),
                       (center - radius * 0.1, center + radius * 0.34),
                       (center + radius * 0.45, center - radius * 0.3)],
                      fill="#29213f", width=round(line * 1.25), joint="curve")
        else:
            draw.ellipse(box, fill=WHITE, width=line,
                         outline=PRIMARY if state == "hover" else "#ab95ef")
        return ImageTk.PhotoImage(image.resize((self._size, self._size),
                                               Image.Resampling.LANCZOS))


class CanvasPicture:
    """The Label calls the image pipeline makes, backed by canvas items.

    Embedded widgets always cover canvas drawings; drawing the avatar as a canvas
    item lets a ring be painted around it.
    """

    def __init__(self, canvas: tk.Canvas, x: int, y: int, placeholder: ImageTk.PhotoImage,
                 text: str, font, fg: str) -> None:
        self.canvas = canvas
        self._placeholder = placeholder
        self._image = canvas.create_image(x, y, image=placeholder)
        self._text = canvas.create_text(x, y, text=text, font=font, fill=fg)

    def configure(self, image=None, text=None, font=None, fg=None, cursor=None, **_options):
        if image is not None:
            self.canvas.itemconfigure(self._image, image=image)
        options = {key: value for key, value in (("text", text), ("font", font), ("fill", fg))
                   if value is not None}
        if options:
            self.canvas.itemconfigure(self._text, **options)
        if cursor is not None:
            self.canvas.configure(cursor=cursor)

    config = configure

    def bind(self, sequence, func, add=None):
        return self.canvas.bind(sequence, func, add)

    def unbind(self, sequence) -> None:
        self.canvas.unbind(sequence)

    def winfo_exists(self) -> bool:
        return bool(self.canvas.winfo_exists())


class IconButton(tk.Canvas):
    """A square dark-theme button with a drawn icon: "fit", "zoom_in" or "zoom_out"."""

    _icons: dict[tuple[str, int, str], ImageTk.PhotoImage] = {}

    def __init__(self, parent: tk.Widget, icon: str, command) -> None:
        self._size = RoundedButton.height_for(small=True)
        super().__init__(parent, width=self._size, height=self._size, bg=parent.cget("bg"),
                         bd=0, highlightthickness=0, takefocus=0, cursor="hand2")
        self._icon, self._command = icon, command
        self._state, self._hovered = "normal", False
        self.bind("<Enter>", lambda _event: self._hover(True))
        self.bind("<Leave>", lambda _event: self._hover(False))
        self.bind("<Button-1>", lambda _event: self._command() if self._state == "normal" else None)
        self._render()

    def configure(self, cnf=None, **kwargs):
        if "state" in kwargs:
            self._state = kwargs.pop("state")
            self._render()
        if kwargs or cnf:
            return super().configure(cnf, **kwargs)

    config = configure

    def _hover(self, hovered: bool) -> None:
        self._hovered = hovered
        self._render()

    def _render(self) -> None:
        self.delete("all")
        enabled = self._state == "normal"
        super().configure(cursor="hand2" if enabled else "arrow")
        if enabled and self._hovered:
            self._fill = shape_photo(self._size, self._size, px(6), NIGHT_BUTTON_HOVER)
            self.create_image(0, 0, image=self._fill, anchor="nw")
        color = WHITE if enabled else NIGHT_DISABLED_FG
        key = self._icon, self._size, color
        if key not in self._icons:
            self._icons[key] = self._draw(self._icon, px(18), color)
        self.create_image(self._size // 2, self._size // 2, image=self._icons[key])

    @staticmethod
    def _draw(icon: str, size: int, color: str) -> ImageTk.PhotoImage:
        scale = 4
        side = size * scale
        line = max(1, round(1.6 * UI_SCALE)) * scale
        image = Image.new("RGBA", (side, side), (0, 0, 0, 0))
        draw = ImageDraw.Draw(image)
        if icon == "fit":
            low, high, arm = side * 0.12, side * 0.88, side * 0.3
            for x, y, dx, dy in ((low, low, 1, 1), (high, low, -1, 1),
                                 (low, high, 1, -1), (high, high, -1, -1)):
                draw.line([(x, y + dy * arm), (x, y), (x + dx * arm, y)], fill=color,
                          width=line, joint="curve")
            draw.rounded_rectangle((side * 0.32, side * 0.36, side * 0.68, side * 0.64),
                                   radius=side * 0.05, outline=color, width=line)
        else:
            center, radius = side * 0.42, side * 0.3
            draw.ellipse((center - radius, center - radius, center + radius, center + radius),
                         outline=color, width=line)
            draw.line([(side * 0.64, side * 0.64), (side * 0.9, side * 0.9)], fill=color,
                      width=round(line * 1.2))
            arm = radius * 0.5
            draw.line([(center - arm, center), (center + arm, center)], fill=color, width=line)
            if icon == "zoom_in":
                draw.line([(center, center - arm), (center, center + arm)], fill=color, width=line)
        return ImageTk.PhotoImage(image.resize((size, size), Image.Resampling.LANCZOS))


class ZoomSlider(tk.Canvas):
    """A horizontal 0-1 slider: accent fill up to a round thumb."""

    def __init__(self, parent: tk.Widget, width: int, on_change, on_release) -> None:
        self._height = px(24)
        super().__init__(parent, width=width, height=self._height, bg=parent.cget("bg"),
                         bd=0, highlightthickness=0, cursor="hand2")
        self._width, self._value, self._enabled = width, 0.0, False
        self._on_change, self._on_release = on_change, on_release
        self._photos: list[ImageTk.PhotoImage] = []
        self.bind("<ButtonPress-1>", self._drag)
        self.bind("<B1-Motion>", self._drag)
        self.bind("<ButtonRelease-1>", lambda _event: self._enabled and self._on_release())
        self._render()

    def set(self, value: float, enabled: bool) -> None:
        if (value, enabled) != (self._value, self._enabled):
            self._value, self._enabled = value, enabled
            self._render()

    def _track(self) -> tuple[int, int]:
        pad = px(9)
        return pad, self._width - pad

    def _drag(self, event) -> None:
        if self._enabled:
            left, right = self._track()
            self._on_change(max(0.0, min(1.0, (event.x - left) / max(1, right - left))))

    def _render(self) -> None:
        self.delete("all")
        left, right = self._track()
        middle, thickness = self._height // 2, px(4)
        x = round(left + (right - left) * self._value)
        accent = PROGRESS if self._enabled else NIGHT_DISABLED_FG
        track = shape_photo(right - left, thickness, thickness // 2, NIGHT_BUTTON_HOVER)
        photos = [track]
        self.create_image(left, middle - thickness // 2, image=track, anchor="nw")
        if x > left:
            fill = shape_photo(max(thickness, x - left), thickness, thickness // 2, accent)
            photos.append(fill)
            self.create_image(left, middle - thickness // 2, image=fill, anchor="nw")
        ring = shape_photo(px(18), px(18), 0, NIGHT_BUTTON_HOVER, circle=True)
        knob = shape_photo(px(12), px(12), 0, accent, circle=True)
        photos += [ring, knob]
        self.create_image(x, middle, image=ring)
        self.create_image(x, middle, image=knob)
        self.configure(cursor="hand2" if self._enabled else "arrow")
        self._photos = photos


class PreviewSurface:
    """The Label calls the image pipeline makes, for the zoomable preview canvas.

    Status text ("正在加载大图…", failures) is drawn as a canvas item; a click
    handler bound here runs only while no image is shown, so it cannot fight panning.
    """

    def __init__(self, canvas: tk.Canvas) -> None:
        self.canvas = canvas
        self.click = None
        self.text = canvas.create_text(0, 0, text="", fill=NIGHT_TEXT, font=ui_font(10),
                                       justify="center")

    def configure(self, text=None, cursor=None, **_options) -> None:
        if text is not None:
            self.canvas.itemconfigure(self.text, text=text)

    config = configure

    def bind(self, sequence, func, add=None) -> None:
        if sequence == "<Button-1>":
            self.click = func

    def unbind(self, sequence) -> None:
        if sequence == "<Button-1>":
            self.click = None

    def winfo_exists(self) -> bool:
        return bool(self.canvas.winfo_exists())


class ScrollableArea(tk.Frame):
    def __init__(self, parent: tk.Widget, on_scroll) -> None:
        super().__init__(parent, bg=colors.bg)
        self.on_scroll = on_scroll
        self.canvas = tk.Canvas(self, bg=colors.bg, highlightthickness=0, bd=0)
        self.bar = ThinScrollbar(self, self._scroll)
        self.canvas.configure(yscrollcommand=self.bar.set)
        self.canvas.pack(side="left", fill="both", expand=True)
        self.bar.pack(side="right", fill="y")
        self.inner = tk.Frame(self.canvas, bg=colors.bg)
        self.window = self.canvas.create_window((0, 0), window=self.inner, anchor="nw")
        self.inner.bind("<Configure>", self._update_region)
        self.canvas.bind("<Configure>", self._resize)
        self.restore_task: str | None = None
        self.pending_pixels = 0.0

    def _cancel_restore(self) -> None:
        if self.restore_task is not None:
            self.after_cancel(self.restore_task)
            self.restore_task = None

    def destroy(self) -> None:
        self._cancel_restore()
        super().destroy()

    def _update_region(self, _event=None) -> None:
        self.canvas.configure(scrollregion=self.canvas.bbox("all"))
        self.on_scroll()

    def _resize(self, event) -> None:
        self.canvas.itemconfigure(self.window, width=event.width)
        self.on_scroll()

    def _scroll(self, *args) -> None:
        self._cancel_restore()
        self.canvas.yview(*args)
        self.on_scroll()

    def _wheel(self, event) -> None:
        # Don't scroll the gallery behind a modal preview.
        try:
            if event.widget.winfo_toplevel() is not self.winfo_toplevel():
                return
            grab = self.grab_current()
            if grab is not None and grab.winfo_toplevel() is not self.winfo_toplevel():
                return
        except (AttributeError, KeyError, tk.TclError):
            return
        self._cancel_restore()
        self.canvas.yview_scroll(-max(-4, min(4, int(event.delta / 120))), "units")
        self.on_scroll()

    def pixels(self) -> float:
        # Navigation or a theme change can happen before Tk lays out the new page.
        if self.restore_task is not None:
            return self.pending_pixels
        return self.canvas.canvasy(0)

    def restore_pixels(self, pixels: float) -> None:
        self._cancel_restore()
        self.pending_pixels = pixels

        def restore():
            self.restore_task = None
            self.inner.update_idletasks()
            if self.restore_task is not None or not self.canvas.winfo_exists():
                return
            region = self.canvas.bbox("all")
            if region:
                self.canvas.configure(scrollregion=region)
                self.canvas.yview_moveto(min(1, pixels / max(1, region[3] - region[1])))
                self.on_scroll()
        self.restore_task = self.after(35, restore)


class DownloaderApp:
    draw_window = None
    draw_mode = False

    def __init__(self, root: tk.Tk) -> None:
        global UI_SCALE, colors
        self.preferences = Preferences.load(preferences_path())
        self.favorites_only = False
        colors = Night if self.preferences.dark else Day
        UI_SCALE = max(1.0, round(root.winfo_fpixels("1i") / 96, 2))
        self.root = root
        configure_ui_font(root)
        root.title("DiiCa 图鉴下载器")
        screen_width, screen_height = root.winfo_screenwidth(), root.winfo_screenheight()
        width = min(px(1360), max(px(960), screen_width - px(80)), screen_width)
        height = min(px(900), max(px(640), screen_height - px(100)), screen_height - px(40))
        x = max(0, (screen_width - width) // 2)
        y = max(0, (screen_height - height) // 2 - px(20))
        root.geometry(f"{width}x{height}+{x}+{y}")
        root.minsize(min(px(900), width), min(px(600), height))
        root.configure(bg=colors.bg)
        root.bind("<Map>", lambda event: set_title_bar_colors(root, colors.card, colors.ink)
                  if event.widget is root else None, add="+")
        self.output_dir = tk.StringVar(value=str(default_output_dir()))
        self.status = tk.StringVar(value="正在读取公开艺人…")
        self.events: queue.Queue[tuple] = queue.Queue()
        self.catalog: dict[str, list[Artist]] = {}
        self.catalog_errors: dict[str, str] = {}
        self.catalog_loading = False
        self.catalog_cancel = threading.Event()
        self.catalog_generation = 0
        self.pack_lists: dict[str, PackList] = {}
        self.artists: list[ArtistRecord] = []
        self.artist_query = tk.StringVar()
        self.search_job: str | None = None
        self.artist: ArtistRecord | None = None
        self.collection: Collection | None = None
        self.view = "artists"
        self.view_generation = 0
        self.detail_states: dict[str, DetailState] = {}
        self.draw_pools = {}
        self.draw_log = DrawLog(preferences_path().with_name("draws.sqlite3"))
        self.detail_cancel = threading.Event()
        self.detail_request_counter = 0
        self.selected_packs: dict[str, set[str]] = {}
        self.selected_items: dict[str, set[str]] = {}
        self.detail_filters: dict[str, tuple[str | None, str | None]] = {}
        self.scroll_positions: dict[str, float] = {}
        self.image_slots: dict[str, ImageSlot] = {}
        self.image_pending: set[tuple[int, str]] = set()
        self.image_visible: set[tuple[int, str]] = set()
        self.image_lock = threading.Lock()
        self.image_queue: queue.Queue[tuple | None] = queue.Queue()
        self.image_cancel = threading.Event()
        self.image_cache: OrderedDict[str, bytes] = OrderedDict()
        self.image_cache_bytes = 0
        self.card_surfaces: OrderedDict[tuple[int, int, bool, bool], ImageTk.PhotoImage] = OrderedDict()
        self.breadcrumb_parts: list[str] = []
        self.modal: tk.Toplevel | None = None
        self.preview_item_id: str | None = None
        self.preview_side = "front"
        self.preview_pending_next = False
        self.preview_image_data: bytes | None = None
        self.preview_resize_job: str | None = None
        self.preview_source: Image.Image | None = None
        self.preview_final = False
        self.preview_fit_mode = True
        self.preview_zoom = 1.0
        self.preview_offset = (0.0, 0.0)
        self.preview_drag: tuple[float, float, float, float] | None = None
        self.preview_quality_job: str | None = None
        self.stage: CardStage | None = None
        self.gallery_motion = Animator(root)
        self.revealed: set[str] = set()
        self.download_cancel = threading.Event()
        self.download_thread: threading.Thread | None = None
        self.download_errors: list[str] = []
        self.closed = False
        self.resize_job: str | None = None
        self._build_shell()
        self.status.trace_add("write", lambda *_args: self._fit_status())
        self.root.bind("<MouseWheel>", lambda event: self.scroll._wheel(event))
        self.root.after(2500, self._follow_system)
        for _ in range(3):
            threading.Thread(target=self._image_worker, daemon=True).start()
        self.root.protocol("WM_DELETE_WINDOW", self._close)
        self.root.bind("<Configure>", self._on_root_resize)
        self.root.bind("<Escape>", self._escape)
        self.root.bind("<Control-f>", self._focus_search)
        self.root.bind("<slash>", self._focus_search)
        self.root.after(80, self._poll_events)
        self._render_artists()
        self.root.after(100, self._refresh_catalog)

    def _save_preferences(self) -> None:
        try:
            self.preferences.save(preferences_path())
        except OSError:
            self.status.set("无法保存偏好设置，本次使用期间仍然有效。")

    def _follow_system(self) -> None:
        self.gallery_motion.enabled = motion_enabled()
        if self.stage:
            self.stage.motion.enabled = self.gallery_motion.enabled
        if self.preferences.theme == "system" and self.modal is None and not self.draw_window:
            self._apply_theme()
        self.root.after(2500, self._follow_system)

    def _theme_menu(self) -> None:
        button = self.theme_button
        choice = tk.StringVar(value=self.preferences.theme)
        menu = tk.Menu(self.root, tearoff=0, font=ui_font(10), bg=colors.card, fg=colors.ink,
                       activebackground=colors.accent_tint, activeforeground=colors.accent_dark)
        for key, title in THEMES.items():
            menu.add_radiobutton(label=title, variable=choice, value=key,
                                 command=lambda k=key: self.root.after_idle(self._choose_theme, k))
        try:
            menu.tk_popup(button.winfo_rootx(), button.winfo_rooty() + button.winfo_height())
        finally:
            menu.destroy()

    def _choose_theme(self, theme: str) -> None:
        self.preferences.theme = theme
        self._save_preferences()
        self._apply_theme()

    def _apply_theme(self) -> None:
        """Rebuild themed widgets, keeping all catalog, download and navigation state."""
        global colors
        if self.preferences.dark == colors.dark:
            return
        self._remember_scroll()
        progress = self.progress.cget("value")
        search_focus = self.root.focus_get() is self.search
        self.artist_query.trace_remove("write", self.search_trace)
        for child in self.root.winfo_children():
            if isinstance(child, tk.Frame):
                child.destroy()
        self.card_surfaces.clear()
        colors = Night if self.preferences.dark else Day
        self.root.configure(bg=colors.bg)
        self._build_shell()
        if self.download_thread is not None:
            self._set_cancel_active(True)
            self.progress.configure(value=progress)
            if self.download_cancel.is_set():
                self._set_cancel_active(False)
        if self.view == "artists":
            self._render_artists()
            if search_focus:
                self.search.focus_set()
        elif self.view in ("packs", "saved"):
            self._render_packs()
        else:
            self._render_detail()
        # DWM setup flushes idle callbacks. Do it only after installing the new
        # viewport and image slots so any pending thumbnail work has a live target.
        set_title_bar_colors(self.root, colors.card, colors.ink)

    def _build_shell(self) -> None:
        top = tk.Frame(self.root, bg=colors.card)
        top.pack(side="top", fill="x")
        tk.Frame(self.root, bg=colors.border, height=hairline()).pack(side="top", fill="x")
        bar = tk.Frame(top, bg=colors.card)
        bar.pack(fill="x", padx=px(GUTTER), pady=px(12))
        logo = load_logo(px(38))
        if logo is not None:
            mark = tk.Label(bar, image=logo, bg=colors.card, bd=0, highlightthickness=0)
            mark._photo = logo
        else:
            mark = tk.Canvas(bar, width=px(5), height=px(20), bg=colors.card, bd=0,
                             highlightthickness=0)
            mark._photo = shape_photo(px(5), px(20), px(2), PINK)
            mark.create_image(0, 0, image=mark._photo, anchor="nw")
        mark.pack(side="left")
        label(bar, "DiiCa", 16, True, fg=colors.accent).pack(side="left", padx=(px(8), px(18)))
        self.mode_buttons = []
        for mode, title, glyph in ((False, "看图图鉴", "grid"), (True, "星光抽卡", "spark")):
            button = self._button(bar, title, lambda m=mode: self._switch_mode(m), icon=glyph)
            button.pack(side="left", padx=(0, px(5)))
            self.mode_buttons.append(button)
        self._paint_mode()
        self.theme_button = self._button(bar, "夜间" if colors.dark else "日间", self._theme_menu,
                                         variant="ghost", icon="night" if colors.dark else "day")
        self.theme_button.pack(side="right", padx=(px(8), 0))
        self.back_button = self._button(bar, "返回", self._back, variant="soft", icon="back")
        self.home_tools = tk.Frame(bar, bg=colors.card)
        self._build_search(self.home_tools)
        self.refresh_button = self._button(self.home_tools, "刷新列表", self._refresh_catalog,
                                           variant="soft", icon="refresh")
        self.refresh_button.pack(side="left", padx=(px(15), 0))
        self.breadcrumb = tk.Frame(bar, bg=colors.card, height=linespace(10, True))
        self.breadcrumb.pack_propagate(False)
        self.breadcrumb.pack(side="left", fill="x", expand=True, padx=(px(8), px(16)))
        self.breadcrumb.bind("<Configure>", self._fit_breadcrumb)

        self.status_dock = status_dock = tk.Frame(self.root, bg=colors.tint)
        status_dock.pack(side="bottom", fill="x")
        tk.Frame(status_dock, bg=colors.border, height=hairline()).pack(fill="x")
        self.status_row = row = tk.Frame(status_dock, bg=colors.tint)
        row.pack(fill="x", padx=px(GUTTER), pady=px(8))
        folder = label(row, "保存到", 9, True, fg=colors.muted)
        folder._icon = ImageTk.PhotoImage(symbol("folder", px(18), colors.accent))
        folder.configure(image=folder._icon, compound="left", text="  保存到")
        folder.pack(side="left")
        self.folder_hint = label(row, "", 9)
        self.folder_hint.pack(side="left", padx=(px(8), px(4)))
        self.folder_button = self._button(row, "更改位置", self._browse, variant="link", small=True)
        self.folder_button.pack(side="left")
        tk.Frame(row, bg=colors.border, width=hairline(), height=px(16)).pack(side="left", padx=px(16))
        self.cancel_button = self._button(row, "取消下载", self._cancel_download, small=True)
        self.progress = ProgressBar(row, px(144), px(7))
        self.status_label = label(row, "", 9, fg=colors.muted, anchor="e", width=1)
        self.status_label.pack(side="left", fill="x", expand=True)
        self.status_label.bind("<Configure>", self._fit_status)
        row.bind("<Configure>", lambda _event: self._update_folder_hint())
        self._update_folder_hint()

        self.action_dock = tk.Frame(self.root, bg=colors.card)
        self.action_dock.pack(side="bottom", fill="x")
        tk.Frame(self.action_dock, bg=colors.border, height=hairline()).pack(fill="x")
        self.action_bar = tk.Frame(self.action_dock, bg=colors.card,
                                   height=RoundedButton.height_for() + 2 * px(12))
        self.action_bar.pack(fill="x", padx=px(GUTTER))
        self.action_bar.pack_propagate(False)

        self.scroll = ScrollableArea(self.root, self._on_scroll)
        self.scroll.pack(side="top", fill="both", expand=True)

    def _button(self, parent, text: str, command,
                primary: bool = False, **options) -> RoundedButton:
        return RoundedButton(parent, text, command, primary, **options)

    def _build_search(self, parent: tk.Widget) -> None:
        # Keep the Entry outside the re-rendered grid so typing and IME selection
        # survive results arriving and the window being resized.
        width, height = px(216), max(px(38), linespace(10) + px(12))
        box = tk.Canvas(parent, width=width, height=height, bg=colors.card, bd=0, highlightthickness=0)
        box.pack(side="left")
        box._backgrounds = [shape_photo(width, height, height // 2, colors.bg, outline=c)
                            for c in (colors.border, colors.accent)]
        surface = box.create_image(0, 0, anchor="nw", image=box._backgrounds[0])
        box._icon = ImageTk.PhotoImage(symbol("search", px(18), colors.muted))
        box.create_image(px(20), height // 2, image=box._icon)
        self.search = tk.Entry(box, textvariable=self.artist_query, bg=colors.bg, fg=colors.ink,
                               font=ui_font(10), bd=0, highlightthickness=0,
                               insertbackground=colors.accent, selectbackground=PRIMARY, selectforeground=WHITE)
        self.search.place(x=px(36), rely=.5, anchor="w", width=width - px(76))
        hint = label(box, "搜索艺人", 10, fg=colors.muted, bg=colors.bg, cursor="xterm")
        hint.bind("<Button-1>", lambda _: self.search.focus_set())
        box.bind("<Button-1>", lambda _: self.search.focus_set())
        clear = label(box, "×", 14, True, fg=colors.accent, bg=colors.bg, cursor="hand2", width=2)
        clear.bind("<Button-1>", lambda _: self._clear_search())
        shortcut = box.create_text(width - px(21), height // 2, text="/", font=ui_font(10), fill=colors.muted)

        def decorate(focused):
            empty = not self.artist_query.get()
            box.itemconfigure(surface, image=box._backgrounds[int(focused)])
            box.itemconfigure(shortcut, state="normal" if empty and not focused else "hidden")
            if empty and not focused:
                hint.place(x=px(37), rely=.5, anchor="w")
            else:
                hint.place_forget()
            if empty:
                clear.place_forget()
            else:
                clear.place(x=width - px(22), rely=.5, anchor="center")

        def changed(*_):
            decorate(self.root.focus_get() is self.search)
            if self.search_job is not None:
                self.root.after_cancel(self.search_job)
            self.search_job = self.root.after(100, self._filter_artists)

        self.search.bind("<FocusIn>", lambda _: decorate(True))
        self.search.bind("<FocusOut>", lambda _: decorate(False))
        self.search.bind("<Return>", self._open_first_match)
        self.search_trace = self.artist_query.trace_add("write", changed)
        decorate(False)

    def _focus_search(self, event):
        if self.view == "artists" and (self.root.focus_get() is not self.search
                                      or event.keysym == "f"):
            self.search.focus_set()
            self.search.selection_range(0, "end")
            return "break"

    def _clear_search(self) -> None:
        self.artist_query.set("")
        self.search.focus_set()

    def _escape(self, _event) -> None:
        if self.view == "artists" and self.artist_query.get():
            self._clear_search()
        elif self.root.focus_get() is self.search:
            self.root.focus_set()
        else:
            self._back()

    def _open_first_match(self, _event) -> None:
        matches = self._matching_artists()
        if matches and self.artist_query.get().strip():
            self._open_artist(matches[0])

    def _filter_artists(self) -> None:
        self.search_job = None
        self.scroll_positions["artists"] = 0
        self._render_artists()

    def _set_layout(self, compact: bool) -> None:
        if compact == self.preferences.compact:
            return
        self.preferences.compact = compact
        self._save_preferences()
        self.scroll_positions["artists"] = 0
        self._render_artists()

    def _matching_artists(self) -> list[ArtistRecord]:
        candidates = self.artists
        if self.favorites_only:
            candidates = [a for a in candidates if a.key in self.preferences.favorites]
        return search_artists(candidates, self.artist_query.get())

    def _choose_tab(self, favorites_only: bool) -> None:
        self.favorites_only = favorites_only
        self.scroll_positions["artists"] = 0
        self._render_artists()

    def _toggle_favorite(self, artist: ArtistRecord) -> None:
        self.preferences.favorites.symmetric_difference_update({artist.key})
        self._save_preferences()
        self.avatars[artist.key].itemconfigure("ring", image=self.rings[artist.key in self.preferences.favorites])
        if self.view == "packs":
            self._sync_favorite_button(artist)
        elif self.favorites_only:
            self._render_artists(keep_pixels=True)
        else:
            self._heart_state(self.hearts[artist.key], artist)
            self.favorite_tab.configure(text=f"收藏  {self._favorite_count()}")

    def _favorite_count(self) -> int:
        return sum(a.key in self.preferences.favorites for a in self.artists)

    def _heart_state(self, button: tk.Label, artist: ArtistRecord, hover=False) -> None:
        saved = artist.key in self.preferences.favorites
        color = colors.heart if saved or hover else colors.muted
        button._photo = ImageTk.PhotoImage(symbol("loved" if saved else "heart", px(19), color))
        button.configure(image=button._photo)

    def _heart_button(self, cell: tk.Frame, artist: ArtistRecord) -> None:
        button = label(cell, cursor="hand2", takefocus=1, width=px(28), height=px(28))
        self.hearts[artist.key] = button
        self._heart_state(button, artist)
        if self.preferences.compact:
            button.pack(side="right", padx=px(6))
        else:
            button.place(relx=1, x=px(3), y=-px(3), anchor="ne")
        for event in ("<Enter>", "<FocusIn>"):
            button.bind(event, lambda _: self._heart_state(button, artist, True))
        for event in ("<Leave>", "<FocusOut>"):
            button.bind(event, lambda _: self._heart_state(button, artist))
        for event in ("<Button-1>", "<Return>", "<space>"):
            button.bind(event, lambda _: self._toggle_favorite(artist))

    def _update_folder_hint(self) -> None:
        value = self.output_dir.get()
        room = max(px(120), int(self.status_row.winfo_width() * 0.36))
        self.folder_hint.configure(text=fit_path(value, measure_font(9), room))

    def _fit_status(self, _event=None) -> None:
        width = self.status_label.winfo_width()
        text = self.status.get()
        if width > 1:
            # Keep a trailing download count such as （42/167） visible.
            font = measure_font(9)
            match = re.search(r"（\d+/\d+）$", text)
            tail = match.group(0) if match else ""
            text = fit_text(text[:len(text) - len(tail)], font,
                            width - font.measure(tail)) + tail
        self.status_label.configure(text=text)

    def _set_breadcrumb(self, parts: list[str]) -> None:
        if self.root.focus_get() is self.search:
            self.root.focus_set()
        self.home_tools.pack_forget()
        if not self.back_button.winfo_manager():
            self.back_button.pack(side="left", before=self.breadcrumb)
        self.breadcrumb_parts = parts
        self._fit_breadcrumb()

    def _fit_breadcrumb(self, _event=None) -> None:
        """Clickable parent segments followed by the current page, fitted to the bar."""
        parts = self.breadcrumb_parts
        width = self.breadcrumb.winfo_width()
        width = width if width > 1 else px(560)
        separator = "  /  "
        trail, current = list(parts[:-1]), parts[-1] if parts else ""
        trail_font, current_font = measure_font(10), measure_font(10, True)
        trail_width = (sum(trail_font.measure(text) for text in trail)
                       + len(trail) * trail_font.measure(separator))
        if trail_width + current_font.measure(current) > width:
            current = fit_text(current, current_font, max(width - trail_width, int(width * 0.6)))
            rest = width - current_font.measure(current) - len(trail) * trail_font.measure(separator)
            trail = [fit_text(text, trail_font, max(0, rest // max(1, len(trail))))
                     for text in trail]
        for child in self.breadcrumb.winfo_children():
            child.destroy()
        for index, text in enumerate(trail):
            segment = label(self.breadcrumb, text, 10, fg=colors.muted, cursor="hand2")
            segment.pack(side="left")
            segment.bind("<Enter>", lambda _event, w=segment: w.configure(fg=colors.accent))
            segment.bind("<Leave>", lambda _event, w=segment: w.configure(fg=colors.muted))
            segment.bind("<Button-1>", lambda _event, i=index: self._open_crumb(i))
            label(self.breadcrumb, separator, 10, fg=colors.muted).pack(side="left")
        label(self.breadcrumb, current, 10, True).pack(side="left")

    def _open_crumb(self, index: int) -> None:
        """Go up to breadcrumb segment index, one level at a time."""
        for _ in range(len(self.breadcrumb_parts) - 1 - index):
            self._back()

    def _set_cancel_active(self, active: bool) -> None:
        self.cancel_button.configure(state="normal" if active else "disabled")
        if active:
            self.cancel_button.pack(side="right", before=self.status_label)
            self.progress.pack(side="right", before=self.status_label, padx=px(14))
        elif self.download_thread is None:
            self.cancel_button.pack_forget()
            self.progress.pack_forget()

    def _browse(self) -> None:
        chosen = filedialog.askdirectory(initialdir=self.output_dir.get(), title="选择图片保存目录")
        if chosen:
            self.output_dir.set(chosen)
            self._update_folder_hint()

    def _width(self) -> int:
        width = self.root.winfo_width()
        return width if width > 100 else 1280

    def _viewport_width(self) -> int:
        width = self.scroll.canvas.winfo_width()
        return width if width > 100 else self._width() - px(14)

    def _side_padding(self) -> int:
        return max(px(GUTTER), (self._viewport_width() - px(MAX_CONTENT)) // 2)

    def _content_width(self) -> int:
        return self._viewport_width() - 2 * self._side_padding()

    def _columns(self, kind: str) -> int:
        gap = px(GAP)
        fit = (self._content_width() + gap) // (px(TILE_MIN[kind]) + gap)
        return max(1, min(TILE_MAX_COLUMNS[kind], fit))

    def _tile_width(self, columns: int) -> int:
        return (self._content_width() - (columns - 1) * px(GAP)) // columns

    def _scroll_key(self) -> str:
        if self.view == "saved":
            return "saved"
        if self.view == "artists":
            return "artists"
        if self.view == "packs" and self.artist:
            return ("draw:" if self.draw_mode else "packs:") + self.artist.key
        if self.collection:
            return "detail:" + self.collection.source.name + ":" + self.collection.id
        return "artists"

    def _remember_scroll(self) -> None:
        self.scroll_positions[self._scroll_key()] = self.scroll.pixels()

    def _begin_render(self, keep_pixels: bool = False) -> tuple[tk.Frame, float]:
        self.gallery_motion.clear()
        self.pack_fan = None
        pixels = self.scroll.pixels() if keep_pixels else self.scroll_positions.get(self._scroll_key(), 0)
        self.view_generation += 1
        self.image_slots = {k: slot for k, slot in self.image_slots.items() if k.startswith("modal:")}
        self.avatars: dict[str, tk.Canvas] = {}
        with self.image_lock:
            self.image_visible.clear()
        self.image_failed: set[tuple[int, str]] = set()
        for child in self.scroll.inner.winfo_children():
            child.destroy()
        content = tk.Frame(self.scroll.inner, bg=colors.bg)
        # Grids bleed into the gutter by the shadow margin; other blocks use _edge().
        content.pack(fill="x", padx=self._side_padding() - px(SHADOW_X),
                     pady=(px(20), px(32)))
        self.content = content
        self.last_render_width = self._width()
        return content, pixels

    def _place_ring(self, canvas: tk.Canvas, artist: ArtistRecord, x: int, y: int, size: int) -> None:
        # All portraits on a page have the same diameter. Share both ring images.
        if not self.avatars:
            self.rings = {saved: ImageTk.PhotoImage(avatar_ring(size, px(2), saved))
                          for saved in (False, True)}
        self.avatars[artist.key] = canvas
        canvas.create_image(x, y, image=self.rings[artist.key in self.preferences.favorites], tags="ring")

    def _sync_favorite_button(self, artist: ArtistRecord) -> None:
        saved = artist.key in self.preferences.favorites
        self.favorite_button.configure(text="已收藏" if saved else "收藏艺人",
                                       icon="loved" if saved else "heart",
                                       variant="favorite" if saved else "secondary")

    def _artist_heading(self, parent: tk.Widget, artist: ArtistRecord, subtitle: str) -> None:
        width, height = self._content_width(), px(118)
        band = tk.Canvas(parent, bg=colors.bg, height=height, bd=0, highlightthickness=0)
        band.pack(fill="x", padx=self._edge(), pady=(0, px(14)))
        # The portrait loads through the existing lazy image pipeline.
        band._background = shape_photo(width, height, px(20), colors.card, outline=colors.border)
        band.create_image(0, 0, anchor="nw", image=band._background)
        size, cx, cy = px(72), px(67), height // 2
        self._place_ring(band, artist, cx, cy, size + px(10))
        image = CanvasPicture(band, cx, cy, shape_photo(size, size, 0, colors.accent_tint, True),
                              artist.name[:1], ui_font(20, True), colors.accent)
        band._portrait = image
        if artist.avatar_uri:
            self._register_image("heading:" + artist.key, image, band, artist.avatar_uri,
                                 (size, size), True)
        left = px(128)
        packs = self._packs(artist)
        if packs and width - left - px(535) >= measure_font(19, True).measure(artist.name):
            self.pack_fan = PackFan(band, packs, self.gallery_motion, self._open_pack,
                                    (width - px(350), cy))
        title = fit_text(artist.name, measure_font(19, True), width - left - px(215))
        band.create_text(left, cy-px(15), text=title, font=ui_font(19, True), fill=colors.ink, anchor="w")
        band.create_text(left, cy+px(20), text=f"{artist.source.name}   /   {subtitle}",
                         font=ui_font(10), fill=colors.muted, anchor="w")
        band._spark = ImageTk.PhotoImage(symbol("spark", px(18), colors.accent))
        band.create_image(width-px(172), cy-px(14), image=band._spark)
        band._mini = ImageTk.PhotoImage(symbol("spark", px(11), PINK))
        band.create_image(width-px(187), cy+px(2), image=band._mini)
        holder = tk.Frame(band, bg=colors.card)
        holder.place(relx=1, x=-px(24), rely=.5, anchor="e")
        self.favorite_button = self._button(holder, "", lambda: self._toggle_favorite(artist),
                                            min_width=px(112))
        self._sync_favorite_button(artist)
        self.favorite_button.pack()

    def _grid(self, parent: tk.Widget, columns: int) -> tk.Frame:
        grid = tk.Frame(parent, bg=colors.bg)
        grid.pack(fill="x")
        return grid

    @staticmethod
    def _edge() -> int:
        return px(SHADOW_X)

    def _card_surface(self, width: int, height: int, hovered: bool,
                      selected: bool) -> ImageTk.PhotoImage:
        """A card body of width x height with a soft shadow in the margins around it."""
        key = width, height, hovered, selected
        if key in self.card_surfaces:
            self.card_surfaces.move_to_end(key)
        else:
            left, top = px(SHADOW_X), px(SHADOW_TOP)
            full = width + 2 * left, height + top + px(SHADOW_BOTTOM)
            radius = px(RADIUS)
            # A CSS-like "0 4px 12px -2px" shadow, a little deeper on hover.
            alpha, drop, blur = (44, px(5), px(7)) if hovered else (21, px(4), px(5))
            spread = px(2)
            shade = Image.new("L", full, 0)
            ImageDraw.Draw(shade).rounded_rectangle(
                (left + spread, top + drop + spread,
                 left + width - 1 - spread, top + drop + height - 1 - spread),
                radius=radius, fill=alpha)
            image = Image.new("RGBA", full, colors.shadow_rgb + (0,))
            image.putalpha(shade.filter(ImageFilter.GaussianBlur(blur)))
            scale = 3 if width * height < 160_000 else 2
            body = Image.new("RGBA", (width * scale, height * scale), (0, 0, 0, 0))
            ImageDraw.Draw(body).rounded_rectangle(
                (0, 0, width * scale - 1, height * scale - 1), radius=radius * scale,
                fill=colors.card, outline=PINK_LINE if selected else colors.outline_hover if hovered else colors.border,
                width=px(2) * scale if selected else hairline() * scale)
            image.alpha_composite(body.resize((width, height), Image.Resampling.LANCZOS),
                                  (left, top))
            self.card_surfaces[key] = ImageTk.PhotoImage(image)
            while len(self.card_surfaces) > 32:
                self.card_surfaces.popitem(last=False)
        return self.card_surfaces[key]

    def _paint_card(self, outer: tk.Canvas) -> None:
        width, height = outer._card_size
        active = outer._hovered or outer._focused
        outer._card_photo = self._card_surface(width, height, active, outer._selected)
        outer.itemconfigure(outer._surface, image=outer._card_photo)
        if outer._active != active:
            outer._active = active
            self._lift(outer, -px(4) if active else 0)
            if active and outer._slot is not None:
                self._shine(outer._slot)

    def _lift(self, outer: tk.Canvas, target: int, delay: int = 0) -> None:
        start = outer._offset
        def move(t):
            outer._move(round(start + (target - start) * ease_out(t)))
        self.gallery_motion.play(outer, 190 if target else 235, move, delay)

    def _shine(self, slot: ImageSlot, source: Image.Image | None = None) -> None:
        motion = self.gallery_motion
        widget = slot.label
        if not motion.enabled or slot.photo is None or widget in motion.tracks:
            return
        # Keep extra pixels only for the duration of the reflection.
        original = source if source is not None else ImageTk.getimage(slot.photo)
        def reflect(t):
            if t >= 1:
                widget.configure(image=slot.photo)
                widget._light = None
                frame = original
            else:
                frame = foil(original, t)
                widget._light = ImageTk.PhotoImage(frame)
                widget.configure(image=widget._light)
            if hasattr(widget, "_check"):
                widget._check.show_background(frame, slot.size)
        motion.play(widget, 590, reflect)

    def _card(self, grid: tk.Frame, index: int, columns: int,
              width: int, height: int, inset: int,
              selected: bool = False) -> tuple[tk.Canvas, tk.Frame]:
        """Place a card whose body is width x height; returns (canvas, content frame)."""
        left, top, bottom = px(SHADOW_X), px(SHADOW_TOP), px(SHADOW_BOTTOM)
        outer = tk.Canvas(grid, bg=colors.bg, width=width + 2 * left, height=height + top + bottom,
                          bd=0, highlightthickness=0)
        column = index % columns
        outer.grid(row=index // columns, column=column, sticky="nw",
                   padx=(0, max(0, px(GAP) - 2 * left) if column < columns - 1 else 0),
                   pady=(0, max(0, px(GAP) - top - bottom)))
        outer._card_size = width, height
        outer._hovered = False
        outer._focused = False
        outer._active = False
        outer._slot = None
        outer._offset = 0
        outer._delay = 32 * (index % columns)
        outer._selected = selected
        outer._surface = outer.create_image(0, 0, anchor="nw")
        self._paint_card(outer)
        inner = tk.Frame(outer, bg=colors.card, width=width - 2 * inset, height=height - 2 * inset)
        inner.place(x=left + inset, y=top + inset)
        inner.pack_propagate(False)
        def move(offset):
            if offset != outer._offset:
                outer._offset = offset
                outer.coords(outer._surface, 0, offset)
                inner.place_configure(y=top + inset + offset)
        outer._move = move
        def sync_hover():
            if not outer.winfo_exists():
                return
            x = outer.winfo_pointerx() - outer.winfo_rootx() - left
            y = outer.winfo_pointery() - outer.winfo_rooty() - top
            hovered = 0 <= x < width and 0 <= y < height
            if hovered != outer._hovered:
                outer._hovered = hovered
                self._paint_card(outer)
        for widget in (outer, inner):
            widget.bind("<Enter>", lambda _event: outer.after_idle(sync_hover), add="+")
            widget.bind("<Leave>", lambda _event: outer.after_idle(sync_hover), add="+")
        return outer, inner

    def _image_frame(self, parent: tk.Widget, width: int, height: int,
                     text: str = "", background: str | None = None,
                     circle: bool = False, radius: int = 0,
                     text_size: int = 9) -> tuple[tk.Frame, tk.Label]:
        background = background or colors.card
        frame = tk.Frame(parent, bg=background, width=width, height=height)
        frame.pack_propagate(False)
        placeholder = shape_photo(width, height, radius, colors.image_bg, circle)
        image = label(frame, text, text_size, bold=circle,
                      fg=colors.accent if circle else colors.muted, bg=background,
                      image=placeholder, compound="center",
                      wraplength=max(px(80), width - px(24)))
        image._placeholder = placeholder
        image.pack(fill="both", expand=True)
        return frame, image

    def _register_image(self, key: str, label: tk.Label, owner: tk.Widget,
                        uri: str | None, size: tuple[int, int],
                        circle: bool = False, on_click=None, radius: int = 0,
                        tile: tk.Canvas | None = None) -> None:
        slot = ImageSlot(label, owner, uri, size, circle, on_click, radius=radius, tile=tile)
        self.image_slots[key] = slot
        if tile is not None:
            tile._slot = slot
        if on_click:
            label.configure(cursor="hand2")
            label.bind("<Button-1>", lambda _event: on_click())
        if not uri:
            label.configure(text="暂无图片", font=ui_font(9), fg=colors.muted)
        self.root.after_idle(self._load_visible_images)

    def _selection_button(self, parent: tk.Widget, selected: bool, command) -> CheckToggle:
        return CheckToggle(parent, selected, command)

    def _update_selection_button(self, button: CheckToggle, selected: bool) -> None:
        button.set(selected)
        if selected:
            self.gallery_motion.play(button, 285, button.pop)
        else:
            self.gallery_motion.cancel(button)

    def _paint_mode(self):
        for mode, button in enumerate(self.mode_buttons):
            active = "gold" if mode else "primary"
            button.configure(variant=active if self.draw_mode == mode else "ghost")

    def _switch_mode(self, draw: bool):
        if self.draw_mode == draw:
            return
        if self.view in ("detail", "saved"):
            self._back()
        self._remember_scroll()
        self.draw_mode = draw
        self._paint_mode()
        if self.view == "artists":
            self._render_artists(keep_pixels=True)
        else:
            self._render_packs()

    def _draw_overview(self):
        try:
            return self.draw_log.overview()
        except (OSError, sqlite3.Error):
            self._notice(self.content, "暂时无法读取本地抽卡记录，请检查存储空间和文件权限。")
            return {}

    def _draw_banner(self, banner, width, height):
        from draw_art import card_back, star_stage
        sky = star_stage(width, round(width * .48))
        start = (sky.height - height) // 2
        banner._photo = ImageTk.PhotoImage(round_corners(
            sky.crop((0, start, width, start + height)), px(22)))
        banner.create_image(0, 0, image=banner._photo, anchor="nw")
        summary = self._draw_overview()
        total = sum(pair[0] for pair in summary.values())
        owned = sum(pair[1] for pair in summary.values())
        lines = [
            ("✦    S T A R L I G H T    ✦", 10, "#ffdb90", -42),
            ("星光抽卡", 24, WHITE, -3),
            (f"累计 {total} 抽     ·     收集 {owned} 张     ·     点亮 {len(summary)} 个卡包"
             if total else "选择艺人和卡包，点亮你的第一张卡", 11, "#e1d8ff", 42),
        ]
        for text, size, color, y in lines:
            banner.create_text(px(54), height // 2 + px(y), text=text,
                               font=ui_font(size, size != 11), fill=color, anchor="w")
        cards = []
        for i, tier in ((-2, "n"), (2, "r"), (-1, "sr"), (1, "ur"), (0, "limited")):
            card = card_back(round(height * .54), round(height * .85), tier)
            image = ImageTk.PhotoImage(card.rotate(-i * 12, Image.Resampling.BICUBIC, expand=True))
            cards.append((i, image, banner.create_image(width * .76, height // 2, image=image)))
        banner._cards = cards
        def fan(t):
            for i, _, obj in cards:
                banner.coords(obj, width * .76 + i * height * (.1 + .31 * ease_out(t)),
                              height * (.49 + abs(i) * .12) + px(12) * (1 - t))
        self.gallery_motion.play(banner, 530, fan)

    def _artist_banner(self, parent: tk.Frame, matches: int) -> None:
        width = self._content_width()
        height = max(px(144), min(px(192), round(width * .15)))
        banner = tk.Canvas(parent, width=width, height=height, bd=0, bg=colors.bg, highlightthickness=0)
        banner.pack(fill="x", padx=self._edge(), pady=(0, px(14)))
        if self.draw_mode:
            self._draw_banner(banner, width, height)
            return
        artwork = "collection-night.webp" if colors.dark else "collection-stage.webp"
        art = stage_background(width, height, asset_path(artwork), colors.dark)
        banner._photo = ImageTk.PhotoImage(round_corners(art, px(22)))
        banner.create_image(0, 0, image=banner._photo, anchor="nw")
        stub = px(68)
        left = stub + px(30)
        center = height // 2
        # Perforation and a decorative barcode form the ticket stub.
        banner.create_line(stub, 0, stub, height, fill=colors.outline_hover,
                           dash=(px(4), px(4)), width=hairline())
        notch = px(10)
        for y in (0, height):
            banner.create_oval(stub-notch, y-notch, stub+notch, y+notch, fill=colors.bg, outline="")
        marks = (2, 1, 4, 1, 2, 3, 1, 1, 3, 1, 2, 4, 1, 2, 1, 1, 3, 2, 1, 4, 2)
        pos = center - px(41)
        for thickness in marks:
            banner.create_rectangle(px(22), pos, px(46), pos + px(thickness),
                                    fill=colors.accent, outline="")
            pos += px(thickness + 2)
        banner._spark = ImageTk.PhotoImage(symbol("spark", px(18), colors.accent))
        banner.create_image(left, center - px(42), image=banner._spark, anchor="w")
        banner.create_text(left + px(25), center - px(42), text="DiiCa  LIVE",
                           font=ui_font(10, True), fill=colors.accent_dark, anchor="w")
        banner.create_text(left - px(2), center - px(2), text="艺人图鉴",
                           font=ui_font(25, True), fill=colors.ink, anchor="w")
        count = f"共 {len(self.artists)} 位艺人"
        if self.catalog_loading and not self.artists:
            count = "正在读取艺人…"
        elif self.artist_query.get().strip():
            count += f"    /    找到 {matches} 位"
        banner.create_text(left, center + px(42), text=count, font=ui_font(11),
                           fill="#d4ceff" if colors.dark else "#5f527f", anchor="w")

    def _artist_tools(self, parent: tk.Frame) -> None:
        bar = tk.Frame(parent, bg=colors.bg)
        bar.pack(fill="x", padx=self._edge(), pady=(0, px(8)))
        self._button(bar, f"全部  {len(self.artists)}", lambda: self._choose_tab(False),
                     variant="ghost" if self.favorites_only else "primary", icon="artists").pack(side="left")
        self.favorite_tab = self._button(bar, f"收藏  {self._favorite_count()}",
                                         lambda: self._choose_tab(True), icon="loved" if self.favorites_only else "heart",
                                         variant="favorite" if self.favorites_only else "ghost")
        self.favorite_tab.pack(side="left", padx=px(6))
        if self.draw_mode:
            self._button(bar, "我的卡包", self._saved_packs, variant="soft",
                         icon="stack").pack(side="left", padx=px(4))
        compact = self.preferences.compact
        for is_list, title, icon in ((True, "列表", "list"), (False, "网格", "grid")):
            self._button(bar, title, lambda mode=is_list: self._set_layout(mode),
                         variant="soft" if compact == is_list else "ghost",
                         icon=icon, small=True).pack(side="right", padx=(px(3), 0))

    def _render_artists(self, keep_pixels: bool = False) -> None:
        if self.view != "artists":
            return
        content, pixels = self._begin_render(keep_pixels)
        self.back_button.pack_forget()
        self.breadcrumb_parts = []
        self._fit_breadcrumb()
        if not self.home_tools.winfo_manager():
            self.home_tools.pack(side="right", before=self.breadcrumb)
        self.refresh_button.configure(state="disabled" if self.catalog_loading else "normal")
        artists = self._matching_artists()
        self._artist_banner(content, len(artists))
        self._artist_tools(content)
        self.hearts = {}
        if self.catalog_errors:
            message = "部分来源暂时无法读取：" + "；".join(
                f"{name}：{error}" for name, error in self.catalog_errors.items())
            self._notice(content, message, retry=self._refresh_catalog)
        if not self.artists and not self.catalog_loading and not self.catalog_errors:
            self._notice(content, "尚无可显示的公开艺人。", retry=self._refresh_catalog,
                         alert=False)
        if self.artists and not artists and not self.catalog_loading:
            if self.favorites_only and not self._favorite_count():
                heart = label(content)
                heart._photo = ImageTk.PhotoImage(symbol("loved", px(40), PINK))
                heart.configure(image=heart._photo)
                heart.pack(pady=(px(30), px(6)))
                label(content, "还没有收藏艺人", 13, True).pack()
                label(content, "点亮艺人头像旁的爱心，就能在这里找到他们。", fg=colors.muted).pack(pady=px(10))
                self._button(content, "浏览全部艺人", lambda: self._choose_tab(False), variant="soft").pack()
            else:
                label(content, "没有找到匹配的艺人", 12, True, fg=colors.muted).pack(pady=(px(40), px(12)))
                self._button(content, "清空搜索", self._clear_search, variant="soft").pack()
        compact = self.preferences.compact
        columns = self._columns("packs" if compact else "artists")
        width = self._tile_width(columns)
        avatar = px(48) if compact else min(px(110), width - px(54))
        side = avatar + px(10)
        size = 11
        name_font = measure_font(size, True)
        height = side + (px(20) if compact else px(42) + name_font.metrics("linespace"))
        grid = self._grid(content, columns)
        rows = artists or ([None] * (2 * columns) if self.catalog_loading else [])
        for index, artist in enumerate(rows):
            outer, cell = self._card(grid, index, columns, width, height, px(10))
            halo = tk.Canvas(cell, width=side, height=side, bg=colors.card, bd=0, highlightthickness=0)
            if compact:
                halo.pack(side="left", padx=(px(4), px(14)))
            else:
                halo.pack(pady=(px(9), px(8)))
            if artist is None:
                halo._shape = shape_photo(avatar, avatar, 0, colors.image_bg, circle=True)
                halo.create_image(side // 2, side // 2, image=halo._shape)
                bar = tk.Canvas(cell, width=px(86), height=px(12), bd=0, bg=colors.card, highlightthickness=0)
                bar._shape = shape_photo(px(86), px(12), px(6), colors.image_bg)
                bar.create_image(0, 0, image=bar._shape, anchor="nw")
                bar.pack(side="left" if compact else "top", pady=px(6))
                continue
            self._place_ring(halo, artist, side // 2, side // 2, side)
            image = CanvasPicture(halo, side // 2, side // 2,
                                  shape_photo(avatar, avatar, 0, colors.accent_tint, circle=True),
                                  artist.name[:1], ui_font(14 if compact else 20, True), colors.accent)
            room = width - px(24) - (side + px(60) if compact else 0)
            name = label(cell, fit_text(artist.name, name_font, room), size, True)
            name.pack(side="left" if compact else "top")
            targets = [cell, halo, name, outer]
            self._heart_button(cell, artist)
            go = lambda a=artist: self._open_artist(a)
            for target in targets:
                target.configure(cursor="hand2")
                target.bind("<Button-1>", lambda _event, f=go: f())
            self._bind_tile_keys(outer, go)
            if artist.avatar_uri:
                self._register_image("artist:" + artist.key, image, halo,
                                     artist.avatar_uri, (avatar, avatar), True, go)
        self._update_actions()
        self.scroll.restore_pixels(pixels)

    def _bind_tile_keys(self, tile: tk.Canvas, open_tile) -> None:
        """Show keyboard focus and scroll the active tile into the viewport."""
        def focus(event):
            tile._focused = event.type == tk.EventType.FocusIn
            self._paint_card(tile)
            if not tile._focused:
                return
            viewport = self.scroll.canvas
            top = tile.winfo_rooty() - viewport.winfo_rooty()
            bottom = top + tile.winfo_height() - viewport.winfo_height()
            delta = top if top < 0 else max(0, bottom)
            if delta:
                self.scroll.restore_pixels(self.scroll.pixels() + delta)

        tile.configure(takefocus=True)
        tile.bind("<FocusIn>", focus)
        tile.bind("<FocusOut>", focus)
        tile.bind("<Return>", lambda _: open_tile())
        tile.bind("<space>", lambda _: open_tile())

    def _notice(self, parent: tk.Widget, message: str, retry=None,
                alert: bool = True) -> None:
        background, border = (colors.alert_bg, colors.alert_border) if alert else (colors.card, colors.border)
        row = tk.Frame(parent, bg=background, highlightbackground=border,
                       highlightcolor=border, highlightthickness=hairline())
        row.pack(fill="x", padx=self._edge(), pady=(0, px(20)))
        if alert:
            dot = tk.Canvas(row, width=px(8), height=px(8), bg=background,
                            bd=0, highlightthickness=0)
            dot._photo = shape_photo(px(8), px(8), 0, colors.alert_dot, circle=True)
            dot.create_image(0, 0, image=dot._photo, anchor="nw")
            dot.pack(side="left", padx=(px(16), 0))
        if retry:
            self._button(row, "重试", retry, small=True).pack(side="right", padx=px(12),
                                                              pady=px(10))
        label(row, message, 10, justify="left", anchor="w",
              wraplength=max(px(240), self._content_width() - px(180))).pack(
                  side="left", fill="x", expand=True, padx=px(12), pady=px(12))

    def _saved_packs(self):
        self._remember_scroll()
        self.view = "saved"
        self.revealed.clear()
        self._render_packs()

    def _render_packs(self, keep_pixels: bool = False) -> None:
        saved = self.view == "saved"
        if not saved and (self.view != "packs" or self.artist is None):
            return
        content, pixels = self._begin_render(keep_pixels)
        artist = self.artist
        self.back_button.configure(state="normal")
        summary = self._draw_overview() if self.draw_mode else {}
        if saved:
            self._set_breadcrumb(["星光抽卡", "我的卡包"])
            try:
                packs = self.draw_log.saved_packs()
            except (OSError, sqlite3.Error):
                self._notice(content, "暂时无法打开我的卡包。", retry=self._render_packs)
                self._update_actions()
                self.scroll.restore_pixels(pixels)
                return
            if packs:
                label(content, "我的卡包", 18, True).pack(anchor="w", padx=self._edge())
                label(content, "按最近抽卡排序   ·   本机保存的卡池与收集进度",
                      10, fg=colors.muted).pack(anchor="w", padx=self._edge(), pady=(px(6), px(20)))
            else:
                self._notice(content, "还没有抽卡记录。选择艺人开始抽卡，卡包会自动收录到这里。",
                             alert=False)
            selected = set()
        else:
            self._set_breadcrumb(["艺人", artist.name])
            state = self.pack_lists.setdefault(artist.key, PackList())
            packs = state.packs or ()
            selected = self.selected_packs.setdefault(artist.key, set())
            subtitle = (f"{len(packs)} 个卡包" if state.packs is not None else
                        "正在读取卡包…" if state.loading else "")
            if self.draw_mode and packs:
                played = sum((pack.source.name, pack.id) in summary for pack in packs)
                subtitle += f"   ·   已点亮 {played} 个"
            self._artist_heading(content, artist, subtitle)
            if state.error:
                self._notice(content, "卡包列表读取失败：" + state.error,
                             retry=lambda a=artist: self._retry_packs(a))
            elif state.packs is not None and not packs:
                self._notice(content, "这位艺人暂无公开卡包。", alert=False)
        columns = self._columns("packs")
        width = self._tile_width(columns)
        inset = px(12)
        cover_width = width - 2 * inset
        cover_height = round(cover_width * COVER_RATIO)
        title_font = measure_font(11, True)
        titles = [compact_title((pack.artist + " · " if saved else "") + pack.title, title_font, cover_width - px(2))
                  for pack in packs]
        lines = max((title.count("\n") + 1 for title in titles), default=1)
        meta_height = max(RoundedButton.height_for(True), px(26))
        height = (2 * inset + cover_height + px(12) + lines * title_font.metrics("linespace")
                  + px(10) + meta_height)
        if self.draw_mode:
            height += px(44)
        grid = self._grid(content, columns)
        for index, pack in enumerate(packs):
            outer, inner = self._card(grid, index, columns, width, height, inset,
                                      not self.draw_mode and pack.id in selected)
            cover, image = self._image_frame(inner, cover_width, cover_height, radius=px(11))
            cover.pack(anchor="w")
            go = lambda p=pack: self._open_pack(p)
            self._register_image("pack:" + pack.id, image, cover, pack.preview_uri,
                                 (cover_width, cover_height), on_click=go, radius=px(11), tile=outer)
            self._bind_tile_keys(outer, go)
            title = label(inner, titles[index], 11, True, justify="left", anchor="nw",
                          wraplength=cover_width + px(8), cursor="hand2")
            title.pack(fill="x", pady=(px(12), 0))
            title.bind("<Button-1>", lambda _event, f=go: f())
            info = tk.Frame(inner, bg=colors.card, height=meta_height)
            info.pack(side="bottom", fill="x")
            info.pack_propagate(False)
            if self.draw_mode:
                key = (pack.source.name, pack.id)
                total, owned = summary.get(key, (0, 0))
                size = pack.item_count
                pool = self.draw_pools.get(key)
                if pool and total == pool.total:
                    size, owned = pool.size, len(pool.seen)
                line = tk.Frame(inner, bg=colors.card)
                line.pack(side="bottom", fill="x", pady=(0, px(9)))
                label(line, f"已收集 {owned} / {size}", 9, True, fg=colors.accent_dark).pack(side="left")
                text = "✦ 全套集齐" if size and owned == size else f"累计 {total} 抽"
                label(line, text, 9, fg=colors.muted).pack(side="right")
                rail = ProgressBar(inner, cover_width, px(4))
                rail.configure(value=100 * owned / max(1, size))
                rail.pack(side="bottom", pady=(0, px(5)))
                self._button(info, "抽卡图鉴", lambda p=pack: self._open_draw(p, "album"),
                             variant="soft", icon="stack", small=True).pack(side="left")
                self._button(info, "抽卡", go, primary=True, icon="spark",
                             min_width=px(94), small=True).pack(side="right")
                continue
            holder: dict[str, object] = {"card": outer}
            def toggle(p=pack, h=holder):
                if p.id in selected:
                    selected.remove(p.id)
                else:
                    selected.add(p.id)
                self._update_selection_button(h["button"], p.id in selected)
                h["card"]._selected = p.id in selected
                self._paint_card(h["card"])
                self._update_actions()
            button = self._selection_button(inner, pack.id in selected, toggle)
            holder["button"] = button
            button.overlay(image, px(7))
            count = self._chip(info, f"{pack.item_count} 张", icon="stack")
            date = format_public_date(pack.published_at_ms)
            if measure_font(9).measure(date) + int(count.cget("width")) + px(12) > cover_width:
                date = date.split(" ")[0]
            label(info, date, 9, fg=colors.muted).pack(side="left")
            count.pack(side="right")
        self._update_actions()
        self.scroll.restore_pixels(pixels)

    def _open_pack(self, pack: Collection) -> None:
        if self.draw_mode:
            self._open_draw(pack)
        else:
            self._open_collection(pack)

    def _open_draw(self, pack: Collection, section="draw") -> None:
        if self.draw_window is not None or self.modal is not None:
            return
        from draw_window import DrawWindow
        self.draw_window = DrawWindow(self, pack, section)

    def _fact(self, parent: tk.Widget, name: str, value: str) -> None:
        column = tk.Frame(parent, bg=colors.bg)
        column.pack(side="left", padx=(0, px(36)))
        label(column, name, 9, fg=colors.muted).pack(anchor="w")
        label(column, value, 11, True, fg=colors.accent).pack(anchor="w", pady=(px(3), 0))

    def _render_detail(self, keep_pixels: bool = False) -> None:
        if self.view != "detail" or self.collection is None:
            return
        content, pixels = self._begin_render(keep_pixels)
        pack = self.collection
        state = self.detail_states.setdefault(pack.id, DetailState())
        header = state.header
        shown = header.collection if header else pack
        self.back_button.configure(state="normal")
        self._set_breadcrumb(["艺人", self.artist.name if self.artist else "", pack.title])
        content_width = self._content_width()
        hero = tk.Frame(content, bg=colors.bg)
        hero.pack(fill="x", padx=self._edge())
        hero_width = max(px(300), min(px(520), round(content_width * 0.4)))
        hero_height = round(hero_width * COVER_RATIO)
        cover, image = self._image_frame(hero, hero_width, hero_height, background=colors.bg,
                                         radius=px(16))
        cover.pack(side="left", anchor="n")
        self._register_image("hero:" + pack.id, image, cover,
                             pack.preview_uri or (header.cover_uri if header else None),
                             (hero_width, hero_height), radius=px(16))
        gap = px(32)
        info = tk.Frame(hero, bg=colors.bg)
        info.pack(side="left", fill="both", expand=True, padx=(gap, 0))
        wrap = max(px(240), content_width - hero_width - gap)
        heading = tk.Frame(info, bg=colors.bg)
        heading.pack(fill="x", pady=(0, px(6)))
        label(heading, fit_text(shown.artist, measure_font(10, True), wrap),
              10, True, fg=colors.accent).pack(side="left")
        label(info, compact_title(shown.title, measure_font(18, True), wrap, max_lines=6),
              18, True, wraplength=wrap + px(8), justify="left",
              anchor="w").pack(anchor="w", fill="x")
        facts = tk.Frame(info, bg=colors.bg)
        facts.pack(anchor="w", pady=(px(16), 0))
        self._fact(facts, "公开日期", format_public_date(shown.published_at_ms))
        self._fact(facts, "卡片", f"{shown.item_count} 张")
        tk.Frame(info, bg=colors.border, height=hairline()).pack(fill="x", pady=px(18))
        label(info, "介绍", 10, True).pack(anchor="w")
        if header is None:
            description, color = "正在读取卡包…", colors.muted
        else:
            description = "\n".join(
                compact_title(line, measure_font(10), wrap, max_lines=10_000)
                for line in header.description.splitlines()) or "暂无描述"
            color = colors.ink if header.description else colors.muted
        label(info, description, 10, fg=color, wraplength=wrap + px(8), justify="left",
              anchor="nw").pack(anchor="w", fill="x", pady=(px(6), 0))
        tk.Frame(content, bg=colors.border, height=hairline()).pack(
            fill="x", padx=self._edge(), pady=(px(32), px(24)))
        section = tk.Frame(content, bg=colors.bg)
        section.pack(fill="x", padx=self._edge(), pady=(0, px(12)))
        label(section, "卡片", 14, True).pack(side="left")
        baseline = max(0, measure_font(14, True).metrics("descent")
                       - measure_font(9).metrics("descent"))
        self.item_count_label = label(section, "", 9, fg=colors.muted)
        self.item_count_label.pack(side="left", anchor="s", padx=(px(12), 0),
                                   pady=(0, baseline))
        self.filter_bar = tk.Frame(content, bg=colors.bg)
        self.filter_bar.pack(fill="x", padx=self._edge())
        self.filter_values = None
        self.empty_label = None
        self.card_columns = self._columns("detail")
        self.card_width = self._tile_width(self.card_columns)
        title_width = self.card_width - 2 * px(10) - px(2)
        self.card_title_lines = max(
            (compact_title(item.title, measure_font(9), title_width, max_lines=2).count("\n") + 1
             for item in state.items.values()), default=2)
        self.card_grid = self._grid(content, self.card_columns)
        self.rendered_items = 0
        self.shown_items = 0
        self._append_items()
        self.detail_tail = tk.Frame(content, bg=colors.bg)
        self.detail_tail.pack(fill="x", pady=(px(8), 0))
        self._update_detail_tail()
        self._update_actions()
        self.scroll.restore_pixels(pixels)

    def _current_filter(self) -> tuple[str | None, str | None]:
        if self.collection is None:
            return None, None
        return getattr(self, "detail_filters", {}).get(self.collection.id, (None, None))

    def _visible_items(self, state: DetailState) -> list[Item]:
        kind, rarity = self._current_filter()
        return [item for item in state.items.values() if item_matches(item, kind, rarity)]

    def _set_filter(self, field: str, value: str | None) -> None:
        if self.collection is None:
            return
        kind, rarity = self._current_filter()
        self.detail_filters[self.collection.id] = ((value, rarity) if field == "kind"
                                                   else (kind, value))
        self._render_detail(keep_pixels=True)

    def _build_filters(self, stacked: bool = False) -> None:
        """Type and rarity chips; rebuilt only when newly loaded cards add options."""
        state = self.detail_states[self.collection.id]
        items = list(state.items.values())
        kinds = tuple(kind for kind in KIND_LABELS if any(item.kind == kind for item in items))
        rarities = tuple(order_rarities(item.rarity for item in items))
        values = kinds, rarities if len(rarities) > 1 else ()
        if values == self.filter_values and not stacked:
            return
        self.filter_values = values
        for child in self.filter_bar.winfo_children():
            child.destroy()
        kind, rarity = self._current_filter()
        groups = [(name, field, (None, *options), current) for name, field, options, current in (
            ("类型", "kind", values[0], kind), ("稀有度", "rarity", values[1], rarity)) if options]
        if not groups:
            return
        rows = tk.Frame(self.filter_bar, bg=colors.bg)
        rows.pack(fill="x", pady=(0, px(16)))
        row = None
        needed = 0
        for index, (name, field, options, current) in enumerate(groups):
            if row is None or stacked:
                row = tk.Frame(rows, bg=colors.bg)
                row.pack(anchor="w", pady=(px(8) if index and stacked else 0, 0))
            group = tk.Frame(row, bg=colors.bg)
            group.pack(side="left", padx=(px(28) if index and not stacked else 0, 0))
            caption = label(group, name, 9, fg=colors.muted)
            caption.pack(side="left", padx=(0, px(10)))
            needed += (px(28) if index else 0) + caption.winfo_reqwidth() + px(10)
            for value in options:
                text = "全部" if value is None else KIND_LABELS.get(value, value)
                button = self._button(group, text, lambda f=field, v=value: self._set_filter(f, v),
                                      variant="primary" if value == current else "secondary",
                                      small=True)
                button.pack(side="left", padx=(0, px(6)))
                needed += button.winfo_reqwidth() + px(6)
        # Sum requested sizes instead of forcing a layout pass: update_idletasks() here
        # fires scroll callbacks mid-render, which can request a page against stale widgets.
        if not stacked and len(groups) > 1 and needed > self._content_width():
            self._build_filters(stacked=True)

    def _item_count_text(self, state: DetailState) -> str:
        total = state.header.collection.item_count if state.header else self.collection.item_count
        loaded = f"已加载 {len(state.items)} / {total} 张"
        return f"显示 {self.shown_items} 张 · {loaded}" if any(self._current_filter()) else loaded

    def _chip(self, parent: tk.Widget, text: str, *, rarity: bool = False,
              icon: str | None = None, palette=None) -> tk.Canvas:
        palette = palette or colors
        font = measure_font(8, True)
        lead = px(17) if icon else 0
        width, height = font.measure(text) + 2 * px(7) + lead, self._chip_height()
        chip = tk.Canvas(parent, width=width, height=height, bg=parent.cget("bg"),
                         bd=0, highlightthickness=0)
        bg, fg = palette.accent_tint, palette.accent
        if rarity:
            rank = RARITY_ORDER.index(text) // 2 if text in RARITY_ORDER else 4
            if rank < 2:
                bg, fg = ("#513a20", "#ffdf96") if palette.dark else ("#fff0cb", "#895100")
            elif rank == 2:
                bg, fg = palette.blush, palette.heart
            elif rank == 3:
                bg, fg = ("#153e48", "#8de9e0") if palette.dark else ("#daf7f3", "#12665f")
            else:
                bg, fg = palette.image_bg, palette.muted
        chip._photo = shape_photo(width, height, height // 2, bg)
        chip.create_image(0, 0, image=chip._photo, anchor="nw")
        if icon:
            chip._icon = ImageTk.PhotoImage(symbol(icon, px(13), fg))
            chip.create_image(px(13), height // 2, image=chip._icon)
        chip.create_text((width + lead) // 2, height // 2, text=text, font=font, fill=fg)
        return chip

    @staticmethod
    def _chip_height() -> int:
        return linespace(8, True) + 2 * px(3)

    def _append_items(self) -> None:
        if self.view != "detail" or self.collection is None or not hasattr(self, "card_grid"):
            return
        state = self.detail_states[self.collection.id]
        selected = self.selected_items.setdefault(self.collection.id, set())
        kind, rarity = self._current_filter()
        width = self.card_width
        inset = px(10)
        image_width = width - 2 * inset
        image_height = round(image_width * CARD_RATIO)
        use_small = image_width <= SMALL_CARD_WIDTH * 1.25
        title_font = measure_font(9)
        lines = getattr(self, "card_title_lines", 2)
        meta_height = max(title_font.metrics("linespace"), self._chip_height(), px(26))
        height = (2 * inset + image_height + px(10) + lines * title_font.metrics("linespace")
                  + px(6) + meta_height)
        items = list(state.items.values())
        for item in items[self.rendered_items:]:
            if not item_matches(item, kind, rarity):
                continue
            if self.empty_label is not None:
                self.empty_label.destroy()
                self.empty_label = None
            index = self.shown_items
            self.shown_items += 1
            outer, inner = self._card(self.card_grid, index, self.card_columns,
                                      width, height, inset, item.id in selected)
            picture, image = self._image_frame(inner, image_width, image_height,
                                               radius=px(10))
            picture.pack()
            open_image = lambda card=item: self._open_card_preview(card)
            self._bind_tile_keys(outer, open_image)
            uri = ((item.small_uri if use_small else item.medium_uri)
                   or item.small_uri or item.uri)
            self._register_image("item:" + item.id, image, picture, uri,
                                 (image_width, image_height), on_click=open_image,
                                 radius=px(10), tile=outer)
            title = label(inner, compact_title(item.title, title_font, image_width - px(2),
                                               max_lines=lines),
                          9, justify="left", anchor="nw", wraplength=image_width + px(8),
                          cursor="hand2")
            title.pack(fill="x", pady=(px(10), 0))
            title.bind("<Button-1>", lambda _event, f=open_image: f())
            meta = tk.Frame(inner, bg=colors.card, height=meta_height)
            meta.pack(fill="x", pady=(px(6), 0))
            meta.pack_propagate(False)
            holder: dict[str, object] = {"card": outer}
            def toggle(card=item, h=holder):
                if card.id in selected:
                    selected.remove(card.id)
                else:
                    selected.add(card.id)
                self._update_selection_button(h["button"], card.id in selected)
                h["card"]._selected = card.id in selected
                self._paint_card(h["card"])
                self._update_actions()
            button = self._selection_button(inner, item.id in selected, toggle)
            holder["button"] = button
            button.overlay(image, px(5))
            room = image_width - px(2)
            if item.kind in KIND_LABELS:
                chip = self._chip(meta, KIND_LABELS[item.kind])
                chip.pack(side="right", padx=(0, px(4)))
                room -= int(chip.cget("width")) + px(8)
            if item.rarity:
                self._chip(meta, fit_text(item.rarity, measure_font(8, True), room - px(14)),
                           rarity=True).pack(side="left")
        self.rendered_items = len(items)
        if (kind or rarity) and not self.shown_items and state.complete and self.empty_label is None:
            self.empty_label = label(self.card_grid, "没有符合条件的卡片", 10, fg=colors.muted)
            self.empty_label.grid(row=0, column=0, sticky="w", padx=self._edge(), pady=px(8))
        if hasattr(self, "item_count_label"):
            self.item_count_label.configure(text=self._item_count_text(state))
        if hasattr(self, "filter_bar"):
            self._build_filters()
        self.root.after_idle(self._load_visible_images)

    def _update_detail_tail(self) -> None:
        # The tail is rebuilt with each render; a page request can arrive in between.
        if (self.view != "detail" or self.collection is None or not hasattr(self, "detail_tail")
                or not self.detail_tail.winfo_exists()):
            return
        for child in self.detail_tail.winfo_children():
            child.destroy()
        state = self.detail_states[self.collection.id]
        if state.error:
            self._notice(self.detail_tail, "卡片列表加载失败：" + state.error,
                         retry=self._request_next_page)
        elif state.loading:
            label(self.detail_tail, "继续读取卡片…", 9, fg=colors.muted).pack(pady=px(12))
        elif state.complete:
            label(self.detail_tail, "已显示全部公开卡片", 9, fg=colors.muted).pack(pady=px(12))

    def _clear_selection(self) -> None:
        if self.view == "packs" and self.artist:
            self.selected_packs[self.artist.key].clear()
            self._render_packs(keep_pixels=True)
        elif self.view == "detail" and self.collection:
            self.selected_items[self.collection.id].clear()
            self._render_detail(keep_pixels=True)

    def _update_actions(self) -> None:
        for child in self.action_bar.winfo_children():
            child.destroy()
        if self.draw_mode and not self.download_thread:
            self.status_dock.pack_forget()
        elif not self.status_dock.winfo_manager():
            self.status_dock.pack(side="bottom", fill="x", before=self.scroll)
        if self.view == "artists" or self.draw_mode:
            self.action_dock.pack_forget()
            return
        if not self.action_dock.winfo_manager():
            self.action_dock.pack(side="bottom", fill="x", before=self.scroll)
        selected = set()
        if self.view == "packs" and self.artist:
            selected = self.selected_packs.setdefault(self.artist.key, set())
            packs = self._packs(self.artist)
            loaded = self.pack_lists.get(self.artist.key, PackList()).packs is not None
            label(self.action_bar, f"已选 {len(selected)} / {len(packs)} 个卡包" if loaded
                  else f"已选 {len(selected)} 个卡包",
                  10, bool(selected), fg=colors.ink if selected else colors.muted).pack(side="left")
            all_button = self._button(self.action_bar, "下载全部卡包",
                                      lambda rows=packs: self._start_pack_download(list(rows)),
                                      primary=not selected, icon="download")
            all_button.pack(side="right")
            all_button.configure(state="normal" if packs else "disabled")
            chosen = [c for c in packs if c.id in selected]
            selected_button = self._button(self.action_bar, f"下载已选 ({len(selected)})",
                                           lambda rows=chosen: self._start_pack_download(rows),
                                           primary=bool(chosen), icon="download")
            selected_button.pack(side="right", padx=(0, px(10)))
            selected_button.configure(state="normal" if chosen else "disabled")
        elif self.view == "detail" and self.collection:
            state = self.detail_states[self.collection.id]
            selected = self.selected_items.setdefault(self.collection.id, set())
            label(self.action_bar, f"已选 {len(selected)} 张卡片",
                  10, bool(selected), fg=colors.ink if selected else colors.muted).pack(side="left")
            all_button = self._button(self.action_bar, "下载整个卡包",
                                      lambda: self._start_pack_download([self.collection]),
                                      primary=not selected, icon="download")
            all_button.pack(side="right")
            cards = [item for item in state.items.values() if item.id in selected]
            chosen = self._button(self.action_bar, f"下载已选 ({len(selected)})",
                                  lambda rows=cards: self._start_item_download(rows),
                                  primary=bool(cards), icon="download")
            chosen.pack(side="right", padx=(0, px(10)))
            chosen.configure(state="normal" if cards else "disabled")
        if selected:
            self._button(self.action_bar, "清空选择", self._clear_selection, variant="link",
                         small=True).pack(side="left", padx=px(10))
        if self.download_thread and self.download_thread.is_alive():
            for child in self.action_bar.winfo_children():
                if isinstance(child, RoundedButton):
                    child.configure(state="disabled")

    def _open_artist(self, artist: ArtistRecord) -> None:
        self._remember_scroll()
        self.revealed.clear()
        self.artist = artist
        self.collection = None
        self.view = "packs"
        self._request_packs(artist)
        self._render_packs()

    def _packs(self, artist: ArtistRecord) -> tuple[Collection, ...]:
        return self.pack_lists.get(artist.key, PackList()).packs or ()

    def _request_packs(self, artist: ArtistRecord) -> None:
        """Read the artist's packs once; later visits reuse them until the list is refreshed."""
        state = self.pack_lists.setdefault(artist.key, PackList())
        if state.loading or state.packs is not None:
            return
        state.loading = True
        state.error = None
        generation, cancel = self.catalog_generation, self.catalog_cancel
        def work():
            try:
                rows = list_collections(artist.source, cancel, artist_id=artist.id)
                self.events.put(("packs", generation, artist.key, sort_packs(rows), None))
            except Cancelled:
                return
            except (DownloadError, OSError, ValueError, TypeError) as exc:
                self.events.put(("packs", generation, artist.key, None, str(exc)))
            except Exception as exc:
                self.events.put(("packs", generation, artist.key, None, f"意外错误：{exc}"))
        threading.Thread(target=work, daemon=True).start()

    def _retry_packs(self, artist: ArtistRecord) -> None:
        self._request_packs(artist)
        self._render_packs(keep_pixels=True)

    def _open_collection(self, collection: Collection) -> None:
        self._remember_scroll()
        self.revealed.clear()
        self.collection = collection
        self.view = "detail"
        self.detail_cancel.set()
        self.detail_cancel = threading.Event()
        self._render_detail()
        state = self.detail_states.setdefault(collection.id, DetailState())
        if state.header is None and not state.loading:
            self._request_next_page()

    def _back(self) -> None:
        if self.modal is not None:
            self._close_modal()
            return
        self._remember_scroll()
        if self.view == "detail":
            self.detail_cancel.set()
            if self.collection is not None:
                state = self.detail_states.get(self.collection.id)
                if state:
                    state.loading = False
                    state.request_id = -1
            self.view = "packs"
            self.collection = None
            self._render_packs()
        elif self.view in ("packs", "saved"):
            self.view = "artists"
            self.artist = None
            self._render_artists()

    def _refresh_catalog(self) -> None:
        if self.catalog_loading:
            return
        self.catalog_loading = True
        self.catalog_errors.clear()
        self.catalog_cancel.set()
        self.catalog_cancel = threading.Event()
        self.catalog_generation += 1
        self.pack_lists.clear()
        self.draw_pools.clear()
        if self.view == "artists":
            self._render_artists(keep_pixels=True)
        def work():
            for source in SOURCES.values():
                try:
                    rows = list_artists(source, self.catalog_cancel)
                    self.events.put(("catalog_source", source.name, rows))
                except Cancelled:
                    return
                except (DownloadError, OSError, ValueError, TypeError) as exc:
                    self.events.put(("catalog_error", source.name, str(exc)))
                except Exception as exc:
                    self.events.put(("catalog_error", source.name, f"意外错误：{exc}"))
            self.events.put(("catalog_done",))
        threading.Thread(target=work, daemon=True).start()

    def _request_next_page(self) -> None:
        if self.view != "detail" or self.collection is None:
            return
        collection = self.collection
        state = self.detail_states.setdefault(collection.id, DetailState())
        if state.loading or state.complete:
            return
        state.loading = True
        state.error = None
        self.detail_request_counter += 1
        token = self.detail_request_counter
        state.request_id = token
        cursor = state.cursor
        seen = set(state.seen_cursors)
        cancel = self.detail_cancel
        def work():
            try:
                page = get_detail_page(collection, cancel, cursor, seen, limit=24)
                self.events.put(("detail_page", token, collection.id, page, seen))
            except Cancelled:
                self.events.put(("detail_cancel", token, collection.id))
            except (DownloadError, OSError, ValueError, TypeError) as exc:
                self.events.put(("detail_error", token, collection.id, str(exc)))
            except Exception as exc:
                self.events.put(("detail_error", token, collection.id, f"意外错误：{exc}"))
        threading.Thread(target=work, daemon=True).start()
        # Only after the request is running, so a UI error can never leave loading stuck.
        self._update_detail_tail()

    def _on_scroll(self) -> None:
        if self.closed:
            return
        self.root.after_idle(self._load_visible_images)
        if self.view != "detail" or self.collection is None:
            return
        state = self.detail_states.get(self.collection.id)
        if not state or state.loading or state.complete or state.error or state.header is None:
            return
        top, bottom = self.scroll.canvas.yview()
        if bottom >= 0.78:
            self._request_next_page()

    def _load_visible_images(self) -> None:
        if self.closed or not self.scroll.canvas.winfo_exists():
            return
        canvas = self.scroll.canvas
        top = canvas.winfo_rooty() - 330
        bottom = canvas.winfo_rooty() + canvas.winfo_height() + 330
        visible: set[tuple[int, str]] = set()
        jobs: list[tuple[int, str, str]] = []
        token = self.view_generation
        for key, slot in list(self.image_slots.items()):
            if not slot.owner.winfo_exists():
                continue
            y = slot.owner.winfo_rooty()
            if slot.owner is self.modal:
                in_view = True
            else:
                in_view = y + slot.owner.winfo_height() >= top and y <= bottom
            if not in_view:
                continue
            if (slot.tile is not None and key not in self.revealed
                    and top + 330 - slot.size[1] <= y <= bottom - 330):
                self.revealed.add(key)
                if self.gallery_motion.enabled and not slot.tile._active:
                    slot.tile._move(px(10))
                    self._lift(slot.tile, 0, slot.tile._delay)
            identity = (token, key)
            visible.add(identity)
            if not slot.uri or slot.photo is not None or identity in self.image_failed:
                continue
            if slot.uri in self.image_cache:
                self.image_cache.move_to_end(slot.uri)
                self._show_image(key, self.image_cache[slot.uri])
            elif identity not in self.image_pending:
                self.image_pending.add(identity)
                jobs.append((token, key, slot.uri))
        with self.image_lock:
            self.image_visible = visible
        for job in jobs:
            self.image_queue.put(job)

    def _image_worker(self) -> None:
        while not self.image_cancel.is_set():
            job = self.image_queue.get()
            if job is None:
                return
            token, key, uri = job
            with self.image_lock:
                wanted = (token, key) in self.image_visible
            if token != self.view_generation or not wanted:
                self.events.put(("image_skipped", token, key))
                continue
            try:
                data = get_preview_bytes(uri, self.image_cancel)
                self.events.put(("image", token, key, uri, data, None))
            except (DownloadError, Cancelled, OSError, ValueError) as exc:
                self.events.put(("image", token, key, uri, None, str(exc)))
            except Exception as exc:
                self.events.put(("image", token, key, uri, None, f"意外错误：{exc}"))

    def _cache_image(self, uri: str, data: bytes) -> None:
        if uri in self.image_cache:
            self.image_cache_bytes -= len(self.image_cache.pop(uri))
        if len(data) > 24_000_000:
            return
        self.image_cache[uri] = data
        self.image_cache_bytes += len(data)
        while self.image_cache_bytes > 64_000_000:  # full-size previews are 1-4 MB each
            _, removed = self.image_cache.popitem(last=False)
            self.image_cache_bytes -= len(removed)

    def _show_image(self, key: str, content: bytes) -> None:
        slot = self.image_slots.get(key)
        if slot is None or not slot.label.winfo_exists():
            return
        if key.startswith("modal:"):
            self._preview_loaded(slot, key, content)
            return
        try:
            image = decode_preview_image(
                content, slot.size, slot.circle,
                allow_upscale=key.startswith(("modal:", "item:", "pack:", "hero:")))
            if slot.radius:
                image = round_corners(image, slot.radius)
            if hasattr(slot.label, "_check"):
                slot.label._check.show_background(image, slot.size)
            photo = ImageTk.PhotoImage(image)
            slot.photo = photo
            slot.label.configure(image=photo, text="")
            if self.pack_fan and key.startswith("pack:"):
                self.pack_fan.show(key[5:], image)
            if key.startswith("hero:") and key not in self.revealed:
                self.revealed.add(key)
                self._shine(slot, image)
            elif slot.tile is not None and slot.tile._active:
                self._shine(slot, image)
            if slot.on_click:
                slot.label.bind("<Button-1>", lambda _event, f=slot.on_click: f())
        except (UnidentifiedImageError, OSError, ValueError) as exc:
            self._image_failed(key, str(exc))

    def _image_failed(self, key: str, _message: str) -> None:
        slot = self.image_slots.get(key)
        if slot is None or not slot.label.winfo_exists():
            return
        self.image_failed.add((self.view_generation, key))
        if key.startswith("modal:"):
            self.stage.stop()
            self._preview_show(None, final=False)
            slot.label.configure(text="图片加载失败\n点击重试")
            slot.label.bind("<Button-1>", lambda _event, k=key: self._retry_image(k))
            return
        if key.startswith("artist:") and slot.circle:
            # A small initial still identifies the artist and can open their packs.
            return
        slot.label.configure(image=getattr(slot.label, "_placeholder", ""),
                             text="图片加载失败\n点击重试", font=ui_font(9),
                             fg=colors.muted if key != "modal:" + str(self.preview_item_id) else NIGHT_TEXT,
                             cursor="hand2")
        slot.label.bind("<Button-1>", lambda _event, k=key: self._retry_image(k))

    def _retry_image(self, key: str) -> None:
        self.image_failed.discard((self.view_generation, key))
        slot = self.image_slots.get(key)
        if slot:
            slot.label.configure(text="正在重试…")
        self._load_visible_images()

    def _open_card_preview(self, item: Item) -> None:
        if self.modal is not None:
            self._set_preview_item(item)
            return
        parent = self.draw_window if self.draw_window is not None else self.root
        modal = tk.Toplevel(parent)
        self.modal = modal
        modal.title(item.title)
        modal.configure(bg=NIGHT)
        screen_height = self.root.winfo_screenheight()
        screen_width = self.root.winfo_screenwidth()
        window_height = min(px(860), screen_height - px(100))
        window_width = min(px(620), screen_width - px(100))
        self.root.update_idletasks()
        x = max(0, parent.winfo_rootx() + (parent.winfo_width() - window_width) // 2)
        y = max(0, parent.winfo_rooty() + (parent.winfo_height() - window_height) // 2)
        modal.geometry(f"{window_width}x{window_height}+{x}+{y}")
        modal.minsize(px(420), px(500))
        modal.resizable(True, True)
        modal.transient(parent)
        use_dark_title_bar(modal)
        set_title_bar_colors(modal, NIGHT, NIGHT_TEXT)
        modal.protocol("WM_DELETE_WINDOW", self._close_modal)
        modal.bind("<Escape>", lambda _event: self._close_modal())
        modal.bind("<Left>", lambda _event: self._navigate_preview(-1))
        modal.bind("<Right>", lambda _event: self._navigate_preview(1))
        modal.bind("<Up>", lambda _event: self._flip_preview())
        modal.bind("<Down>", lambda _event: self._flip_preview())
        modal.bind("<b>", lambda _event: self._flip_preview())
        modal.bind("<B>", lambda _event: self._flip_preview())
        modal.bind("<r>", lambda _event: self._rotate_preview())
        modal.bind("<R>", lambda _event: self._rotate_preview())
        modal.bind("<MouseWheel>", self._preview_wheel)
        for sequence in ("<plus>", "<equal>", "<KP_Add>"):
            modal.bind(sequence, lambda _event: self._zoom_step(ZOOM_STEP))
        for sequence in ("<minus>", "<KP_Subtract>"):
            modal.bind(sequence, lambda _event: self._zoom_step(1 / ZOOM_STEP))
        modal.bind("<Key-0>", lambda _event: self._preview_fit())
        modal.bind("<Configure>", lambda event: self._schedule_preview_resize()
                   if event.widget is modal else None)
        top = tk.Frame(modal, bg=NIGHT)
        top.pack(side="top", fill="x", padx=px(20), pady=(px(16), px(8)))
        self._button(top, "关闭  ×", self._close_modal, variant="night",
                     small=True).pack(side="right", anchor="n", padx=(px(10), 0))
        self.preview_rotate = self._button(top, "旋转", self._rotate_preview, variant="night",
                                           icon="rotate", small=True)
        self.preview_rotate.pack(side="right", anchor="n", padx=(px(12), 0))
        heading = tk.Frame(top, bg=NIGHT)
        heading.pack(side="left", fill="x", expand=True)
        self.preview_title = label(heading, item.title, 11, True, fg=WHITE, justify="left",
                                   anchor="w", wraplength=px(430))
        self.preview_title.pack(anchor="w", fill="x")
        self.preview_tags = tk.Frame(heading, bg=NIGHT)
        self.preview_tags.pack(anchor="w", pady=(px(5), 0))
        bottom = tk.Frame(modal, bg=NIGHT)
        bottom.pack(side="bottom", fill="x", padx=px(20), pady=(px(8), px(18)))
        self.preview_prev_button = self._button(bottom, "← 上一张",
                                                lambda: self._navigate_preview(-1),
                                                variant="night")
        self.preview_prev_button.pack(side="left")
        self.preview_next_button = self._button(bottom, "下一张 →",
                                                lambda: self._navigate_preview(1),
                                                variant="night")
        self.preview_next_button.pack(side="right")
        center = tk.Frame(bottom, bg=NIGHT)
        center.pack(side="left", expand=True)
        position = tk.Frame(center, bg=NIGHT)
        position.pack(side="left")
        self.preview_counter = label(position, "", 9, True, fg="#e3d9ff")
        self.preview_counter.pack()
        self.preview_rail = tk.Canvas(position, width=px(56), height=px(4), bg=NIGHT,
                                      bd=0, highlightthickness=0)
        self.preview_rail.pack(pady=(px(3), 0))
        self.preview_rail.create_line(0, px(2), px(56), px(2), fill="#443959", width=px(2))
        self.preview_marker = self.preview_rail.create_line(0, px(2), px(9), px(2),
                                                           fill=PINK, width=px(3), capstyle="round")
        self.preview_position = 0.0
        self.preview_flip_button = self._button(center, "查看背面", self._flip_preview,
                                                variant="soft", small=True, icon="flip")
        self.preview_flip_button.pack(side="left", padx=(px(14), 0))
        zoom_row = tk.Frame(modal, bg=NIGHT)
        zoom_row.pack(side="bottom", fill="x", padx=px(20), pady=(px(4), 0))
        tools = tk.Frame(zoom_row, bg=NIGHT)
        tools.pack()
        self.preview_fit_button = IconButton(tools, "fit", self._preview_fit)
        self.preview_fit_button.pack(side="left")
        self.preview_zoom_button = self._button(
            tools, "100%  ▾", self._zoom_menu, variant="night", small=True,
            min_width=measure_font(9, True).measure("400%  ▾") + 2 * px(14))
        self.preview_zoom_button.pack(side="left", padx=(px(10), px(14)))
        self.preview_zoom_out = IconButton(tools, "zoom_out", lambda: self._zoom_step(1 / ZOOM_STEP))
        self.preview_zoom_out.pack(side="left")
        self.preview_slider = ZoomSlider(tools, px(150), self._zoom_slide, self._preview_settle)
        self.preview_slider.pack(side="left", padx=px(4))
        self.preview_zoom_in = IconButton(tools, "zoom_in", lambda: self._zoom_step(ZOOM_STEP))
        self.preview_zoom_in.pack(side="left")
        self.preview_stage = tk.Frame(modal, bg=NIGHT)
        self.preview_stage.pack(side="top", fill="both", expand=True, padx=px(8))
        self.preview_canvas = tk.Canvas(self.preview_stage, bg=NIGHT, bd=0, highlightthickness=0)
        self.preview_canvas.pack(fill="both", expand=True)
        self.preview_halo = self.preview_canvas.create_image(0, 0, anchor="nw")
        self.stage = CardStage(self.preview_canvas)
        self.preview_surface = PreviewSurface(self.preview_canvas)
        self.preview_canvas.bind("<ButtonPress-1>", self._preview_press)
        self.preview_canvas.bind("<B1-Motion>", self._preview_motion)
        self.preview_canvas.bind("<ButtonRelease-1>", self._preview_release)
        self.preview_canvas.bind("<Double-Button-1>", self._preview_double)
        self.preview_canvas.bind("<Configure>", lambda _event: self._schedule_preview_resize())
        modal.grab_set()
        modal.focus_set()
        self.preview_side = "front"
        self.preview_direction = 1
        self._set_preview_item(item)

    def _set_preview_item(self, item: Item, *, paging=False) -> None:
        if self.modal is None:
            return
        if self.preview_quality_job:
            self.preview_canvas.after_cancel(self.preview_quality_job)
            self.preview_quality_job = None
        if self.preview_item_id is not None:
            if self.stage:
                effect = ("flip" if item.id == self.preview_item_id and not paging else
                          "next" if self.preview_direction > 0 else "prev")
                self.stage.prepare(effect, reverse=self.preview_side == "front")
            self.image_slots.pop("modal:" + self.preview_item_id, None)
        self.preview_item_id = item.id
        self.preview_pending_next = False
        self.preview_image_data = None
        self.modal.title(item.title)
        self.preview_title.configure(text=item.title)
        back = self.preview_side == "back" and bool(item.back_uri)
        uri, smaller = preview_uris(item, back)
        key = "modal:" + item.id
        self.image_failed.discard((self.view_generation, key))
        if uri not in self.image_cache:
            self._preview_begin(next((self.image_cache[u] for u in smaller if u in self.image_cache),
                                     None))
        self._register_image(key, self.preview_surface, self.modal, uri, (1, 1))
        if uri in self.image_cache:
            self.image_cache.move_to_end(uri)
            self._show_image(key, self.image_cache[uri])
        self._preview_tags(item, back)
        self.preview_flip_button.configure(text="查看正面" if back else "查看背面",
                                           state="normal" if item.back_uri else "disabled")
        self._update_preview_controls()
        self._schedule_preview_resize()

    def _preview_tags(self, item: Item, back: bool) -> None:
        for widget in self.preview_tags.winfo_children():
            widget.destroy()
        if item.rarity:
            badge = self._chip(self.preview_tags, item.rarity, rarity=True, icon="spark", palette=Night)
            badge.pack(side="left", padx=(0, px(9)))
        meta = "  ·  ".join(filter(None, (KIND_LABELS.get(item.kind), "背面" if back else "正面")))
        label(self.preview_tags, meta, 9, fg=NIGHT_TEXT).pack(side="left")

    def _flip_preview(self) -> None:
        if self.modal is None or self.preview_item_id is None:
            return
        if self.draw_window:
            item = self.draw_window.hits[self.draw_window.cursor].item
        elif self.collection:
            item = self.detail_states[self.collection.id].items.get(self.preview_item_id)
        else:
            return
        if item is None or not item.back_uri:
            return
        self.preview_side = "back" if self.preview_side == "front" else "front"
        key = "modal:" + item.id
        self.image_failed.discard((self.view_generation, key))
        self.image_pending.discard((self.view_generation, key))
        self._set_preview_item(item)

    def _update_preview_controls(self) -> None:
        if self.modal is None or self.preview_item_id is None:
            return
        if self.draw_window:
            index = self.draw_window.cursor
            total = len(self.draw_window.hits)
            can_next = index + 1 < total
        elif self.collection:
            state = self.detail_states[self.collection.id]
            items = [item.id for item in self._visible_items(state)]
            if self.preview_item_id not in items:
                return
            index = items.index(self.preview_item_id)
            can_next = index + 1 < len(items) or not state.complete
            total = (len(items) if any(self._current_filter()) else
                     state.header.collection.item_count if state.header else len(items))
        else:
            return
        self.preview_prev_button.configure(state="normal" if index > 0 else "disabled")
        self.preview_next_button.configure(
            state="normal" if can_next and not self.preview_pending_next else "disabled")
        self.preview_counter.configure(text=f"{index + 1} / {total}")
        self.gallery_motion.cancel(self.preview_rail)
        start = self.preview_position
        target = index / max(1, total - 1)
        def slide(t):
            self.preview_position = start + (target - start) * ease_out(t)
            x = px(2 + 43 * self.preview_position)
            self.preview_rail.coords(self.preview_marker, x, px(2), x + px(9), px(2))
        if start != target:
            self.gallery_motion.play(self.preview_rail, 260, slide)

    def _navigate_preview(self, direction: int) -> None:
        if self.modal is not None and self.draw_window:
            # Index by draw position. Two adjacent pulls may be the same card.
            draw = self.draw_window
            target = draw.cursor + direction
            if 0 <= target < len(draw.hits):
                draw.cursor = target
                self.preview_direction = direction
                self._set_preview_item(draw.hits[target].item, paging=True)
            return
        if self.modal is None or self.collection is None or self.preview_item_id is None:
            return
        state = self.detail_states[self.collection.id]
        items = self._visible_items(state)
        index = next((i for i, card in enumerate(items)
                      if card.id == self.preview_item_id), -1)
        next_index = index + direction
        self.preview_direction = direction
        if 0 <= next_index < len(items):
            self._set_preview_item(items[next_index])
        elif direction > 0 and next_index == len(items) and not state.complete:
            self.preview_pending_next = True
            self.preview_next_button.configure(state="disabled")
            self.preview_counter.configure(text="正在加载下一张…")
            if not state.loading:
                self._request_next_page()

    def _advance_preview_after_page(self) -> None:
        if not self.preview_pending_next or self.collection is None or self.modal is None:
            return
        state = self.detail_states[self.collection.id]
        items = self._visible_items(state)
        index = next((i for i, card in enumerate(items)
                      if card.id == self.preview_item_id), -1)
        if 0 <= index + 1 < len(items):
            self._set_preview_item(items[index + 1])
        elif state.complete:
            self.preview_pending_next = False
            self._update_preview_controls()
        elif not state.loading:
            self._request_next_page()

    def _schedule_preview_resize(self) -> None:
        if self.modal is None:
            return
        if self.preview_resize_job:
            self.modal.after_cancel(self.preview_resize_job)
        self.preview_resize_job = self.modal.after(110, self._resize_preview)

    def _resize_preview(self) -> None:
        """Re-lay out after a window resize: refit in fit mode, otherwise keep the zoom."""
        self.preview_resize_job = None
        if self.modal is None or self.preview_item_id is None:
            return
        self.preview_title.configure(wraplength=max(px(150), self.modal.winfo_width() - px(210)))
        if self.glow_size != self._preview_view():
            self._render_preview()

    # ---- zoomable preview -------------------------------------------------------------

    def _preview_view(self) -> tuple[int, int]:
        return self.preview_canvas.winfo_width(), self.preview_canvas.winfo_height()

    def _preview_fit_zoom(self) -> float:
        width, height = self._preview_view()
        margin = 2 * px(12)
        return fit_zoom(self.preview_source.size, (max(1, width - margin), max(1, height - margin)))

    def _preview_begin(self, placeholder: bytes | None) -> None:
        """Reset for a new card, showing a cached smaller version when there is one."""
        self.preview_surface.unbind("<Button-1>")
        self.preview_surface.configure(text="正在加载大图…")
        image = None
        if placeholder:
            try:
                image = self._decode_preview(placeholder)
            except (UnidentifiedImageError, OSError, ValueError):
                image = None
        self._preview_show(image, final=False)

    @staticmethod
    def _decode_preview(content: bytes) -> Image.Image:
        with Image.open(io.BytesIO(content)) as opened:
            opened.load()
            return ImageOps.exif_transpose(opened).convert("RGB")

    def _preview_loaded(self, slot: ImageSlot, key: str, content: bytes) -> None:
        try:
            image = self._decode_preview(content)
        except (UnidentifiedImageError, OSError, ValueError) as exc:
            self._image_failed(key, str(exc))
            return
        slot.photo = PREVIEW_LOADED
        self.preview_image_data = content
        self.preview_surface.unbind("<Button-1>")
        self._preview_show(image, final=True)

    def _preview_show(self, image: Image.Image | None, final: bool) -> None:
        """Show image fitted to the window; zooming is enabled once the full size is in."""
        self.preview_source, self.preview_final = image, final and image is not None
        self.glow_size = None
        self.preview_fit_mode = True
        self.preview_drag = None
        if image is not None:
            self.preview_surface.configure(text="")
        self._render_preview()

    def _render_preview(self, fast: bool = False) -> None:
        """Draw the visible part of the image at the current zoom, centred or panned."""
        canvas = self.preview_canvas
        width, height = self._preview_view()
        canvas.coords(self.preview_surface.text, width / 2, height / 2)
        source = self.preview_source
        if source is None or width <= 2 or height <= 2:
            if not self.stage.previous:
                canvas.itemconfigure(self.preview_halo, image="")
            self.stage.show(None, (0, 0), (width, height))
            canvas.configure(cursor="")
            self._update_zoom_controls()
            return
        if self.glow_size != (width, height):
            self.glow_size = (width, height)
            self.glow_photo = ImageTk.PhotoImage(preview_glow(source, self.glow_size, NIGHT))
            canvas.itemconfigure(self.preview_halo, image=self.glow_photo)
        if self.preview_fit_mode:
            self.preview_zoom = self._preview_fit_zoom()
        zoom = self.preview_zoom
        shown = (max(1, round(source.width * zoom)), max(1, round(source.height * zoom)))
        left, top = clamp_view(self.preview_offset, shown, (width, height))
        self.preview_offset = left, top
        x0, y0 = max(0.0, left), max(0.0, top)
        x1, y1 = min(float(width), left + shown[0]), min(float(height), top + shown[1])
        size = max(1, round(x1 - x0)), max(1, round(y1 - y0))
        # Rounded display sizes can put the box a hair past the image edge.
        box = (max(0.0, (x0 - left) / zoom), max(0.0, (y0 - top) / zoom),
               min(float(source.width), (x1 - left) / zoom),
               min(float(source.height), (y1 - top) / zoom))
        frame = source.resize(size, Image.Resampling.BILINEAR if fast else Image.Resampling.LANCZOS,
                              box=box)
        if size == shown:
            frame = round_corners(frame, px(10))  # the whole card is in view
        self.stage.show(frame, (round(x0), round(y0)), (width, height))
        canvas.configure(cursor="fleur" if shown[0] > width or shown[1] > height
                         else "hand2" if self.preview_fit_mode and self.preview_final else "")
        self._update_zoom_controls()
        if self.preview_quality_job:
            canvas.after_cancel(self.preview_quality_job)
            self.preview_quality_job = None
        if fast:
            self.preview_quality_job = canvas.after(160, self._preview_settle)

    def _preview_settle(self) -> None:
        self.preview_quality_job = None
        if self.modal is not None:
            self._render_preview()

    def _set_preview_zoom(self, zoom: float, anchor: tuple[float, float] | None = None,
                          fast: bool = True) -> None:
        if self.modal is None or not self.preview_final:
            return
        self.stage.stop()
        fit = self._preview_fit_zoom()
        low, high = zoom_limits(fit)
        zoom = max(low, min(high, zoom))
        if self.preview_fit_mode:
            self.preview_zoom = fit
        width, height = self._preview_view()
        anchor = anchor or (width / 2, height / 2)
        self.preview_offset = zoom_at(self.preview_offset, self.preview_zoom, zoom, anchor)
        self.preview_zoom = zoom
        self.preview_fit_mode = abs(zoom - fit) < 1e-6
        self._render_preview(fast)

    def _zoom_step(self, factor: float) -> None:
        self._set_preview_zoom(self.preview_zoom * factor)

    def _zoom_slide(self, position: float) -> None:
        if self.preview_final:
            self._set_preview_zoom(slider_zoom(position, *zoom_limits(self._preview_fit_zoom())))

    def _preview_fit(self) -> None:
        if self.modal is not None and self.preview_final:
            self.stage.stop()
            self.preview_fit_mode = True
            self._render_preview()

    def _rotate_preview(self) -> None:
        """Rotate only the displayed bitmap. Switching side or card decodes it anew."""
        if self.modal is not None and self.preview_final and self.preview_source is not None:
            if self.stage:
                self.stage.prepare("rotate")
            self._preview_show(self.preview_source.transpose(Image.Transpose.ROTATE_270), final=True)

    def _zoom_menu(self) -> None:
        menu = tk.Menu(self.modal, tearoff=0, font=ui_font(9))
        menu.add_command(label="适应窗口", command=self._preview_fit)
        for zoom in ZOOM_PRESETS:
            menu.add_command(label=f"{round(zoom * 100)}%",
                             command=lambda z=zoom: self._set_preview_zoom(z, fast=False))
        button = self.preview_zoom_button
        menu.tk_popup(button.winfo_rootx(), button.winfo_rooty() + button.winfo_height())

    def _update_zoom_controls(self) -> None:
        enabled = self.preview_final and self.preview_source is not None
        state = "normal" if enabled else "disabled"
        for control in (self.preview_fit_button, self.preview_rotate, self.preview_zoom_out, self.preview_zoom_in,
                        self.preview_zoom_button):
            control.configure(state=state)
        if enabled:
            low, high = zoom_limits(self._preview_fit_zoom())
            self.preview_zoom_button.configure(text=f"{round(self.preview_zoom * 100)}%  ▾")
            self.preview_slider.set(slider_position(self.preview_zoom, low, high), True)
        else:
            self.preview_zoom_button.configure(text="—  ▾")
            self.preview_slider.set(0.0, False)

    def _preview_pointer(self) -> tuple[float, float] | None:
        canvas = self.preview_canvas
        x = canvas.winfo_pointerx() - canvas.winfo_rootx()
        y = canvas.winfo_pointery() - canvas.winfo_rooty()
        width, height = self._preview_view()
        return (x, y) if 0 <= x < width and 0 <= y < height else None

    def _preview_wheel(self, event):
        if event.delta:
            self._set_preview_zoom(self.preview_zoom * WHEEL_STEP ** (event.delta / 120),
                                   self._preview_pointer())
        return "break"  # never let the main list scroll behind the preview

    def _preview_press(self, event) -> None:
        if self.preview_source is None:
            if self.preview_surface.click:
                self.preview_surface.click(event)
            return
        self.preview_drag = (event.x, event.y, *self.preview_offset)

    def _preview_motion(self, event) -> None:
        if self.preview_drag is None:
            return
        x, y, left, top = self.preview_drag
        if self.preview_fit_mode:
            if self.preview_final and (self.stage.shift or abs(event.x - x) > px(5)):
                self.stage.drag(event.x - x)
            return
        self.preview_offset = (left + event.x - x, top + event.y - y)
        self._render_preview(fast=True)

    def _preview_release(self, _event) -> None:
        if self.preview_drag is not None:
            self.preview_drag = None
            if self.preview_fit_mode:
                if self.stage.shift:
                    origin = self.draw_window.cursor if self.draw_window else self.preview_item_id
                    if abs(self.stage.shift) >= px(56):
                        self._navigate_preview(1 if self.stage.shift < 0 else -1)
                    if origin == (self.draw_window.cursor if self.draw_window else self.preview_item_id):
                        self.stage.snap_back()
                return
            if self.preview_quality_job:
                self.preview_canvas.after_cancel(self.preview_quality_job)
            self._preview_settle()

    def _preview_double(self, event) -> None:
        if not self.preview_final:
            return
        if self.preview_fit_mode:
            target = 1.0 if self._preview_fit_zoom() < 0.95 else self._preview_fit_zoom() * 2
            self._set_preview_zoom(target, (event.x, event.y), fast=False)
        else:
            self._preview_fit()

    def _close_modal(self) -> None:
        if self.modal is None:
            return
        self.stage.stop()
        self.stage = None
        self.gallery_motion.cancel(self.preview_rail)
        if self.preview_resize_job:
            self.modal.after_cancel(self.preview_resize_job)
            self.preview_resize_job = None
        for key in list(self.image_slots):
            if key.startswith("modal:"):
                del self.image_slots[key]
        if self.preview_quality_job:
            self.preview_canvas.after_cancel(self.preview_quality_job)
            self.preview_quality_job = None
        self.modal.grab_release()
        self.modal.destroy()
        self.modal = None
        if self.draw_window is not None:
            self.draw_window.grab_set()
            self.draw_window.focus_set()
        self.preview_item_id = None
        self.preview_pending_next = False
        self.preview_image_data = None
        self.preview_source = None
        self.glow_photo = None
        self.preview_final = False

    def _start_pack_download(self, packs: list[Collection]) -> None:
        if not packs or (self.download_thread and self.download_thread.is_alive()):
            return
        output = Path(self.output_dir.get())
        self._start_download(
            f"下载 {len(packs)} 个卡包",
            lambda cancel, progress: download_collections(packs, output, cancel, progress),
        )

    def _start_item_download(self, items: list[Item]) -> None:
        if not items or self.collection is None or (self.download_thread and self.download_thread.is_alive()):
            return
        output = Path(self.output_dir.get())
        state = self.detail_states[self.collection.id]
        pack = state.header.collection if state.header else self.collection
        context = list(state.items.values())
        self._start_download(
            f"下载 {len(items)} 张卡片",
            lambda cancel, progress: download_selected_items(pack, items, output, cancel,
                                                             progress, context),
        )

    def _start_download(self, label: str, target) -> None:
        self.download_cancel = threading.Event()
        self.download_errors.clear()
        self.progress.configure(value=0)
        self.status.set(label + "…")
        self._set_cancel_active(True)
        def progress(message: str, done: int, total: int) -> None:
            self.events.put(("download_progress", message, done, total))
        def work():
            try:
                result = target(self.download_cancel, progress)
                self.events.put(("download_done", result))
            except Cancelled:
                self.events.put(("download_cancelled",))
            except (DownloadError, OSError, ValueError, TypeError) as exc:
                self.events.put(("download_error", str(exc)))
            except Exception as exc:
                self.events.put(("download_error", f"意外错误：{exc}"))
        self.download_thread = threading.Thread(target=work, daemon=True)
        self.download_thread.start()
        self._update_actions()

    def _cancel_download(self) -> None:
        self.download_cancel.set()
        self.status.set("正在取消下载…")
        self._set_cancel_active(False)

    def _download_finished(self) -> None:
        self.download_thread = None
        self._set_cancel_active(False)
        self._update_actions()

    def _poll_events(self) -> None:
        try:
            while True:
                event = self.events.get_nowait()
                kind = event[0]
                if kind == "catalog_source":
                    _, name, rows = event
                    self.catalog[name] = rows
                    self.catalog_errors.pop(name, None)
                    self.artists = order_artists(
                        [artist for source_rows in self.catalog.values() for artist in source_rows])
                    self.status.set(f"已读取 {len(self.artists)} 位艺人…")
                    if self.view == "artists":
                        self._render_artists(keep_pixels=True)
                elif kind == "catalog_error":
                    _, name, error = event
                    self.catalog_errors[name] = error
                    if self.view == "artists":
                        self._render_artists(keep_pixels=True)
                elif kind == "catalog_done":
                    self.catalog_loading = False
                    self.status.set(f"已找到 {len(self.artists)} 位艺人。")
                    if self.view == "artists":
                        self._render_artists(keep_pixels=True)
                elif kind == "packs":
                    _, generation, key, rows, error = event
                    state = self.pack_lists.get(key)
                    if generation != self.catalog_generation or state is None:
                        continue
                    state.loading = False
                    state.packs, state.error = rows, error
                    if error:
                        self.status.set("卡包列表读取失败：" + error)
                    if self.view == "packs" and self.artist and self.artist.key == key:
                        self._render_packs(keep_pixels=True)
                elif kind == "detail_page":
                    _, token, pack_id, page, seen = event
                    if (self.view != "detail" or self.collection is None or
                            self.collection.id != pack_id or
                            self.detail_states[pack_id].request_id != token):
                        continue
                    state = self.detail_states[pack_id]
                    first = state.header is None
                    state.header = page.detail
                    state.cursor = page.next_cursor
                    state.seen_cursors = seen
                    state.complete = page.next_cursor is None
                    state.loading = False
                    state.error = None
                    for item in page.detail.items:
                        state.items[item.id] = item
                    if first:
                        self._render_detail(keep_pixels=True)
                    else:
                        self._append_items()
                        self._update_detail_tail()
                    self._advance_preview_after_page()
                    self._update_preview_controls()
                    self.status.set(f"{self.collection.title}：已加载 {len(state.items)} 张卡片")
                    self.root.after_idle(self._on_scroll)
                elif kind in ("detail_error", "detail_cancel"):
                    _, token, pack_id, *rest = event
                    if (self.view != "detail" or self.collection is None or
                            self.collection.id != pack_id or
                            self.detail_states[pack_id].request_id != token):
                        continue
                    state = self.detail_states[pack_id]
                    state.loading = False
                    if kind == "detail_error":
                        state.error = rest[0]
                        self.status.set("卡片列表加载失败：" + rest[0])
                    if self.preview_pending_next:
                        self.preview_pending_next = False
                        self._update_preview_controls()
                        self.preview_counter.configure(text="加载失败，点击下一张重试")
                    self._update_detail_tail()
                elif kind == "image_skipped":
                    self.image_pending.discard((event[1], event[2]))
                    self.root.after_idle(self._load_visible_images)
                elif kind == "image":
                    _, token, key, uri, data, error = event
                    self.image_pending.discard((token, key))
                    if data:
                        self._cache_image(uri, data)
                    if token != self.view_generation:
                        continue
                    slot = self.image_slots.get(key)
                    if slot is None or slot.uri != uri:
                        continue
                    if error:
                        self._image_failed(key, error)
                    elif data:
                        self._show_image(key, data)
                elif kind == "download_progress":
                    _, message, done, total = event
                    self.progress.configure(value=min(100, done * 100 / total) if total else 0)
                    self.status.set(f"{message}（{done}/{total}）")
                    if message.startswith(("失败：", "缺少图片链接：")):
                        self.download_errors.append(message)
                elif kind == "download_done":
                    result = event[1]
                    self._download_finished()
                    self.progress.configure(value=100)
                    summary = (f"下载完成：新保存 {result.saved}，跳过 {result.skipped}，"
                               f"失败 {result.failed}。")
                    self.status.set(summary)
                    if result.failed:
                        details = "\n".join(self.download_errors[:8])
                        messagebox.showwarning("部分图片未下载", summary + "\n" + details)
                elif kind == "download_cancelled":
                    self._download_finished()
                    self.status.set("已取消。再次下载会跳过已完成的文件。")
                elif kind == "download_error":
                    self._download_finished()
                    self.status.set("下载失败：" + event[1])
                    messagebox.showerror("下载失败", event[1])
        except queue.Empty:
            pass
        if not self.closed:
            self.root.after(80, self._poll_events)

    def _on_root_resize(self, event) -> None:
        if event.widget is not self.root or self.closed:
            return
        if self.resize_job:
            self.root.after_cancel(self.resize_job)
        self.resize_job = self.root.after(180, self._reflow)

    def _reflow(self) -> None:
        self.resize_job = None
        # Tiles are sized to the exact content width, so any width change re-lays them out.
        if self._width() == getattr(self, "last_render_width", 0):
            return
        if self.view == "artists":
            self._render_artists(keep_pixels=True)
        elif self.view in ("packs", "saved"):
            self._render_packs(keep_pixels=True)
        else:
            self._render_detail(keep_pixels=True)

    def _close(self) -> None:
        self.closed = True
        self.gallery_motion.clear()
        self.catalog_cancel.set()
        self.detail_cancel.set()
        self.download_cancel.set()
        self.image_cancel.set()
        for _ in range(3):
            self.image_queue.put(None)
        if self.modal:
            self._close_modal()
        if self.draw_window is not None:
            self.draw_window.close()
        self.root.destroy()


def main() -> None:
    enable_high_dpi()
    load_bundled_font()
    set_app_id()
    root = tk.Tk()
    apply_app_icon(root)
    DownloaderApp(root)
    root.mainloop()


if __name__ == "__main__":
    main()
