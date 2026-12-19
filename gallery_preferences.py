"""Per-user gallery preferences. No account or remote storage is involved."""
from __future__ import annotations

import json
import os
import tempfile
from dataclasses import dataclass, field
from pathlib import Path


THEMES = {"system": "跟随系统", "light": "日间", "dark": "夜间"}


def preferences_path() -> Path:
    base = Path(os.environ["LOCALAPPDATA"]) if os.environ.get("LOCALAPPDATA") else Path.home() / ".config"
    return base / "DiiCaDownloader" / "preferences.json"


def system_dark() -> bool:
    if os.name == "nt":
        import winreg
        try:
            with winreg.OpenKey(winreg.HKEY_CURRENT_USER,
                                r"Software\Microsoft\Windows\CurrentVersion\Themes\Personalize") as key:
                return winreg.QueryValueEx(key, "AppsUseLightTheme")[0] == 0
        except OSError:
            pass
    return False


@dataclass
class Preferences:
    theme: str = "system"
    compact: bool = False
    favorites: set[str] = field(default_factory=set)
    draw_sound: bool = True

    @property
    def dark(self) -> bool:
        return system_dark() if self.theme == "system" else self.theme == "dark"

    @classmethod
    def load(cls, path: Path) -> Preferences:
        try:
            raw = json.loads(path.read_text(encoding="utf-8"))
        except (OSError, ValueError):
            return cls()
        if not isinstance(raw, dict):
            return cls()
        theme = raw.get("theme")
        favorites = raw.get("favorites")
        return cls(
            theme if isinstance(theme, str) and theme in THEMES else "system",
            raw.get("compact") is True,
            {key for key in favorites if isinstance(key, str) and key} if isinstance(favorites, list) else set(),
            raw.get("draw_sound") is not False,
        )

    def save(self, path: Path) -> None:
        data = dict(theme=self.theme, compact=self.compact, favorites=sorted(self.favorites),
                    draw_sound=self.draw_sound)
        path.parent.mkdir(exist_ok=True, parents=True)
        stream = tempfile.NamedTemporaryFile(mode="w", encoding="utf-8", dir=path.parent, delete=False)
        temporary = Path(stream.name)
        try:
            with stream:
                json.dump(data, stream)
            temporary.replace(path)
        finally:
            temporary.unlink(missing_ok=True)
