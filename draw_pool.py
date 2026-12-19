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
    """The active catalog and its latest local collection snapshot."""

    def __init__(self, items: Iterable[Item]) -> None:
        unique = {item.id: item for item in items if item.id and item.id.strip()}
        if not unique:
            raise ValueError("这个卡包暂无可抽取的公开卡片。")
        self.items = unique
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
        self.restore({})

    def restore(self, counts: dict[str, int]) -> None:
        self.counts = counts
        self.seen = self.items.keys() & counts.keys()
        self.total = sum(counts.values())

    def percentage(self, tier: str) -> float:
        return 100 * WEIGHTS[tier] / self.weight if tier in self.groups else 0.

    def album(self, selection: str = "all") -> tuple[Hit, ...]:
        """Keep the pack's order when switching between unlocked and missing cards."""
        return tuple(Hit(item, ALIASES.get(rarity_key(item.rarity), "n"), False)
                     for key, item in self.items.items()
                     if selection == "all" or (key in self.seen) == (selection == "owned"))

    def draw(self, count: int, choose=randbelow) -> tuple[Hit, ...]:
        hits = self.roll(count, self.seen, choose)
        for hit in hits:
            key = hit.item.id
            self.counts[key] = self.counts.get(key, 0) + 1
            self.seen.add(key)
        self.total += count
        return hits

    def roll(self, count, collected, choose=randbelow) -> tuple[Hit, ...]:
        """Preview a full batch without modifying progress until the save succeeds."""
        if count not in (1, 10):
            raise ValueError("只能单抽或十连。")
        seen = set(collected)
        hits = []
        for _ in range(count):
            ticket = choose(self.weight)
            for tier, group in self.groups.items():
                ticket -= WEIGHTS[tier]
                if ticket < 0:
                    item = group[choose(len(group))]
                    hits.append(Hit(item, tier, item.id not in seen))
                    seen.add(item.id)
                    break
        return tuple(hits)
