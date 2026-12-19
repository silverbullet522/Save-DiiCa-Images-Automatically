"""Independent local simulation. Pool membership comes from the whole public pack."""
from __future__ import annotations

from dataclasses import dataclass
from secrets import randbelow
from typing import Iterable
from unicodedata import normalize

from downloader import Item


# Keep these in sync with the web and Android clients. These are simulation weights.
WEIGHTS = {"limited": 1, "ur": 3, "sr": 12, "r": 29, "n": 55}
NAMES = {"limited": "限定", "ur": "UR", "sr": "SR", "r": "R", "n": "N"}
ALIASES = {
    name: tier for tier, names in {
        "limited": ("リミテッド", "limited", "lr", "l", "lim"),
        "ur": ("ウルトラレア", "ultra rare", "ur"),
        "sr": ("スーパーレア", "super rare", "sr", "ssr"),
        "r": ("レア", "rare", "r"),
        "n": ("ノーマル", "normal", "n"),
    }.items() for name in names
}


def rarity_key(value: str | None) -> str:
    return normalize("NFKC", value or "").strip().lower()


@dataclass(frozen=True)
class Hit:
    item: Item
    tier: str
    new: bool


class DrawPool:
    """One in-memory session per source and pack. Drawing never mutates the catalog."""

    def __init__(self, items: Iterable[Item]) -> None:
        unique = {item.id: item for item in items if item.id and item.id.strip()}
        if not unique:
            raise ValueError("这个卡包暂无可抽取的公开卡片。")
        groups = {code: [] for code in WEIGHTS}
        self.unknown = 0
        for item in unique.values():
            key = rarity_key(item.rarity)
            if key not in ALIASES:
                self.unknown += 1
            groups[ALIASES.get(key, "n")].append(item)
        self.groups = {code: tuple(group) for code, group in groups.items() if group}
        self.weight = sum(WEIGHTS[code] for code in self.groups)
        self.size = len(unique)
        self.seen: set[str] = set()
        self.total = 0

    def percentage(self, tier: str) -> float:
        return 100 * WEIGHTS[tier] / self.weight if tier in self.groups else 0.

    def draw(self, count: int, choose=randbelow) -> tuple[Hit, ...]:
        if count not in (1, 10):
            raise ValueError("只能单抽或十连。")
        hits = []
        for _ in range(count):
            ticket = choose(self.weight)
            for tier, group in self.groups.items():
                ticket -= WEIGHTS[tier]
                if ticket < 0:
                    item = group[choose(len(group))]
                    hits.append(Hit(item, tier, item.id not in self.seen))
                    self.seen.add(item.id)
                    self.total += 1
                    break
        return tuple(hits)
