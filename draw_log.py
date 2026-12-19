"""Local draw journal. Each card position is recorded, including repeats."""

from __future__ import annotations

import json
import sqlite3
import time
from contextlib import closing, contextmanager
from dataclasses import asdict, dataclass, replace
from pathlib import Path

from downloader import SOURCES, Collection, Item
from draw_pool import DrawPool, Hit


@dataclass(frozen=True)
class Round:
    timestamp: float
    hits: tuple[Hit, ...]


class DrawLog:
    """One SQLite transaction per round. Progress is derived from the same rows."""

    def __init__(self, path: Path) -> None:
        self.path = path

    @contextmanager
    def _open(self):
        self.path.parent.mkdir(parents=True, exist_ok=True)
        with closing(sqlite3.connect(self.path, timeout=.6)) as db:
            db.executescript("""
                CREATE TABLE IF NOT EXISTS rounds(
                    id INTEGER PRIMARY KEY, source TEXT NOT NULL, pack TEXT NOT NULL, created REAL NOT NULL
                );
                CREATE INDEX IF NOT EXISTS by_pack ON rounds(source, pack, id);
                CREATE TABLE IF NOT EXISTS packs(
                    source TEXT NOT NULL, pack TEXT NOT NULL, artist_id TEXT NOT NULL,
                    artist TEXT NOT NULL, title TEXT NOT NULL, cover TEXT, size INTEGER NOT NULL,
                    catalog TEXT NOT NULL, PRIMARY KEY(source, pack)
                ) WITHOUT ROWID;
                CREATE TABLE IF NOT EXISTS cards(
                    batch INTEGER NOT NULL, slot INTEGER NOT NULL, item TEXT NOT NULL,
                    title TEXT NOT NULL, tier TEXT NOT NULL, first INTEGER NOT NULL,
                    PRIMARY KEY(batch, slot)
                ) WITHOUT ROWID;
            """)
            with db:
                yield db

    @staticmethod
    def _counts(db, key):
        return dict(db.execute("""
            SELECT item, count(*) FROM rounds JOIN cards ON rounds.id = batch
            WHERE source = ? AND pack = ? GROUP BY item
        """, key))

    def counts(self, key):
        with self._open() as db:
            return self._counts(db, key)

    def overview(self):
        if not self.path.exists():
            return {}
        with self._open() as db:
            return {(source, pack): (total, owned) for source, pack, total, owned in db.execute("""
                SELECT source, pack, count(*), count(DISTINCT item)
                FROM rounds JOIN cards ON rounds.id = batch GROUP BY source, pack
            """)}

    def saved_packs(self) -> tuple[Collection, ...]:
        if not self.path.exists():
            return ()
        with self._open() as db:
            return tuple(Collection(SOURCES[source], pack, name, artist_id, artist, size, preview_uri=cover)
                         for source, pack, name, artist_id, artist, size, cover in db.execute("""
                SELECT source, pack, title, artist_id, artist, size, cover FROM packs
                JOIN (SELECT source, pack, max(id) AS last_draw FROM rounds GROUP BY source, pack)
                USING(source, pack) ORDER BY last_draw DESC
            """) if source in SOURCES)

    def catalog(self, key) -> list[Item]:
        with self._open() as db:
            row = db.execute("SELECT catalog FROM packs WHERE source = ? AND pack = ?", key).fetchone()
            return [Item(**item) for item in json.loads(row[0])] if row else []

    def draw(self, pack: Collection, pool: DrawPool, count: int) -> tuple[Hit, ...]:
        key = (pack.source.name, pack.id)
        # Keep one public catalog per pack, separately from historical pulls.
        catalog = json.dumps([asdict(item) for item in pool.items.values()], ensure_ascii=False)
        with self._open() as db:
            # Serialize even two copies of the EXE drawing on the same pack.
            db.execute("BEGIN IMMEDIATE")
            counts = self._counts(db, key)
            hits = pool.roll(count, counts)
            db.execute("""
                INSERT INTO packs VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT(source, pack) DO UPDATE SET
                    title=excluded.title, artist=excluded.artist, artist_id=excluded.artist_id,
                    cover=excluded.cover, size=excluded.size, catalog=excluded.catalog
                WHERE catalog != excluded.catalog OR title != excluded.title OR cover IS NOT excluded.cover
            """, (*key, pack.artist_id, pack.artist, pack.title, pack.preview_uri, pool.size, catalog))
            batch = db.execute("INSERT INTO rounds(source, pack, created) VALUES (?, ?, ?)",
                               (*key, time.time())).lastrowid
            db.executemany("INSERT INTO cards VALUES (?, ?, ?, ?, ?, ?)",
                           ((batch, index, hit.item.id, hit.item.title, hit.tier, hit.new)
                            for index, hit in enumerate(hits)))
        for hit in hits:
            counts[hit.item.id] = counts.get(hit.item.id, 0) + 1
        pool.restore(counts)
        return hits

    def history(self, key, pool: DrawPool, offset: int, limit: int) -> tuple[int, list[Round]]:
        """Newest first, keeping names and rarities as drawn even if a pack changes."""
        with self._open() as db:
            db.execute("BEGIN")
            total, = db.execute("SELECT count(*) FROM rounds WHERE source = ? AND pack = ?", key).fetchone()
            pages = []
            for batch, timestamp in db.execute("""
                SELECT id, created FROM rounds WHERE source = ? AND pack = ?
                ORDER BY id DESC LIMIT ? OFFSET ?
            """, (*key, limit, offset)):
                hits = []
                for item_id, title, tier, first in db.execute("""
                    SELECT item, title, tier, first FROM cards WHERE batch = ? ORDER BY slot
                """, (batch,)):
                    item = pool.items.get(item_id)
                    snapshot = replace(item, title=title) if item else Item(item_id, title, None)
                    hits.append(Hit(snapshot, tier, bool(first)))
                pages.append(Round(timestamp, tuple(hits)))
        return total, pages
