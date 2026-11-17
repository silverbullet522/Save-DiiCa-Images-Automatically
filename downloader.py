"""Download public Utoniq collection previews without a phone or proxy."""

from __future__ import annotations

import hashlib
import json
import os
import re
import socket
import threading
import time
import urllib.error
import urllib.request
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
from dataclasses import dataclass, replace
from datetime import datetime
from pathlib import Path
from typing import Callable, Iterable
from urllib.parse import urlparse


DIICA_ENDPOINT = "https://diica.api.utoniq.com/graphql"
UTONIQ_ENDPOINT = "https://api.utoniq.com/graphql"


@dataclass(frozen=True)
class Source:
    name: str
    endpoint: str
    artist_id: str | None = None
    # Sent as x-utoniq-application-key, as the official app does. Without it the DiiCa
    # API answers with an old 2020-2022 data set instead of the current collections.
    application_key: str | None = None


SOURCES = {
    "DiiCa": Source("DiiCa", DIICA_ENDPOINT, application_key="diica"),
    "Liella": Source("Liella", UTONIQ_ENDPOINT, "jqC953f59ThhTrHQN1D7yVyATII2"),
    "Liyuu": Source("Liyuu", UTONIQ_ENDPOINT, "WtykYOWcQXgrmMokHJPtZy6Z3Hf1"),
}

COLLECTIONS_QUERY = """
query PublicCollections($artistId: ID, $pageInput: PageInputDate) {
  userCollections(artistId: $artistId, pageInput: $pageInput) {
    edges {
      node {
        ... on Collection {
          id
          title
          artist { id displayName avatar { mediumUri uri } }
          itemCount
          startedAt
          thumbnail { mediumUri uri }
        }
      }
    }
    pageInfo { hasNextPage endCursor }
  }
}
"""

# The artists the official DiiCa app lists on its home screen.
ORGANIZATION_ARTISTS_QUERY = """
query OrganizationArtists {
  organization { topDisplayArtistIds }
}
"""

ARTIST_FIELDS = "id displayName avatar { mediumUri uri }"

DETAIL_QUERY = """
query PublicCollectionDetail($collectionId: ID!, $pageInput: PageInput) {
  collection(id: $collectionId) {
    id
    title
    description
    startedAt
    artist { id displayName }
    thumbnail { mediumUri uri }
    itemCount
    collectionItems(pageInput: $pageInput) {
      edges {
        node {
          ... on CollectionItem {
            id
            item {
              id
              title
              type
              rarity { name }
              thumbnail {
                front { smallUri mediumUri uri }
                back { smallUri mediumUri uri }
              }
            }
          }
        }
      }
      pageInfo { hasNextPage endCursor }
    }
  }
}
"""

IMAGE_EXTENSIONS = {
    "image/png": ".png",
    "image/jpeg": ".jpg",
    "image/webp": ".webp",
    "image/gif": ".gif",
    "image/avif": ".avif",
}


class DownloadError(Exception):
    """An API, data, or image error suitable for display to the user."""


class Cancelled(Exception):
    """The user cancelled the current operation."""


@dataclass(frozen=True)
class Artist:
    source: Source
    id: str
    name: str
    avatar_uri: str | None = None


@dataclass(frozen=True)
class Collection:
    source: Source
    id: str
    title: str
    artist_id: str
    artist: str
    item_count: int
    published_at_ms: int | None = None
    preview_uri: str | None = None
    artist_avatar_uri: str | None = None


@dataclass(frozen=True)
class Item:
    id: str
    title: str
    uri: str | None
    small_uri: str | None = None
    medium_uri: str | None = None
    kind: str | None = None  # "audio", "video", "wallpaper" or "merch"
    rarity: str | None = None
    back_uri: str | None = None
    back_small_uri: str | None = None
    back_medium_uri: str | None = None


@dataclass(frozen=True)
class Detail:
    collection: Collection
    description: str
    cover_uri: str | None
    items: tuple[Item, ...]


@dataclass(frozen=True)
class DetailPage:
    detail: Detail
    next_cursor: str | None


@dataclass
class DownloadStats:
    saved: int = 0
    skipped: int = 0
    failed: int = 0


def check_cancel(cancel: threading.Event) -> None:
    if cancel.is_set():
        raise Cancelled()


def _retry_pause(attempt: int, cancel: threading.Event) -> None:
    if cancel.wait(attempt):
        raise Cancelled()


def _graphql(source: Source, query: str, variables: dict, cancel: threading.Event) -> dict:
    body = json.dumps({"query": query, "variables": variables}).encode("utf-8")
    headers = {"Content-Type": "application/json", "Accept": "application/json"}
    if source.application_key:
        headers["x-utoniq-application-key"] = source.application_key
    request = urllib.request.Request(source.endpoint, data=body, headers=headers, method="POST")
    for attempt in range(1, 4):
        check_cancel(cancel)
        try:
            with urllib.request.urlopen(request, timeout=20) as response:
                payload = json.load(response)
            break
        except urllib.error.HTTPError as exc:
            if exc.code in (401, 403):
                raise DownloadError("公开接口要求登录或访问规则已更改。") from exc
            if exc.code in (429, 500, 502, 503, 504) and attempt < 3:
                _retry_pause(attempt, cancel)
                continue
            raise DownloadError(f"接口请求失败：HTTP {exc.code}") from exc
        except (urllib.error.URLError, TimeoutError, socket.timeout) as exc:
            if attempt < 3:
                _retry_pause(attempt, cancel)
                continue
            raise DownloadError(f"无法连接 {source.name} 接口：{exc}") from exc
        except (json.JSONDecodeError, UnicodeDecodeError) as exc:
            raise DownloadError(f"{source.name} 接口返回了无法解析的数据。") from exc
    if not isinstance(payload, dict):
        raise DownloadError(f"{source.name} 接口返回格式不正确。")
    if payload.get("errors"):
        message = str(payload["errors"][0].get("message", "未知错误"))[:160]
        raise DownloadError(f"{source.name} 接口错误：{message}")
    data = payload.get("data")
    if not isinstance(data, dict):
        raise DownloadError(f"{source.name} 接口没有返回数据。")
    return data


def _page_info(connection: dict, seen_cursors: set[str]) -> str | None:
    page = connection.get("pageInfo")
    if not isinstance(page, dict):
        raise DownloadError("接口没有返回分页信息。")
    if not page.get("hasNextPage"):
        return None
    cursor = page.get("endCursor")
    if not isinstance(cursor, str) or not cursor or cursor in seen_cursors:
        raise DownloadError("接口返回了重复或无效的分页游标，已停止以免循环。")
    seen_cursors.add(cursor)
    return cursor


def _timestamp_ms(value: object) -> int | None:
    if value is None or isinstance(value, bool):
        return None
    try:
        timestamp = int(value)
    except (TypeError, ValueError, OverflowError):
        return None
    return timestamp if timestamp > 0 else None


def list_artists(source: Source, cancel: threading.Event) -> list[Artist]:
    """The artists a source shows: DiiCa's official home list, or a source's single artist.

    Names and avatars are read in batches of aliased artist(id) lookups. An id the
    server no longer knows (a removed artist) comes back null and is left out.
    """
    if source.artist_id:
        ids = [source.artist_id]
    else:
        data = _graphql(source, ORGANIZATION_ARTISTS_QUERY, {}, cancel)
        listed = (data.get("organization") or {}).get("topDisplayArtistIds")
        if not isinstance(listed, list):
            raise DownloadError(f"{source.name} 艺人列表格式已更改。")
        ids = list(dict.fromkeys(str(artist_id) for artist_id in listed if artist_id))
    artists = []
    for offset in range(0, len(ids), 20):
        batch = ids[offset:offset + 20]
        declarations = ", ".join(f"$a{index}: ID!" for index in range(len(batch)))
        fields = " ".join(f"a{index}: artist(id: $a{index}) {{ {ARTIST_FIELDS} }}"
                          for index in range(len(batch)))
        data = _graphql(source, f"query PublicArtists({declarations}) {{ {fields} }}",
                        {f"a{index}": artist_id for index, artist_id in enumerate(batch)}, cancel)
        for index, artist_id in enumerate(batch):
            node = data.get(f"a{index}")
            if not isinstance(node, dict):
                continue
            avatar = node.get("avatar") or {}
            artists.append(Artist(source, artist_id, str(node.get("displayName") or "未知艺人"),
                                  avatar.get("mediumUri") or avatar.get("uri")))
    return artists


def list_collections(
    source: Source,
    cancel: threading.Event,
    on_page: Callable[[int], None] | None = None,
    artist_id: str | None = None,
) -> list[Collection]:
    """List public collections: one artist's (artist_id or the source's), else all of them."""
    collections: dict[str, Collection] = {}
    seen_cursors: set[str] = set()
    cursor: str | None = None
    while True:
        check_cancel(cancel)
        page_input: dict[str, object] = {"limit": 20}
        if cursor:
            page_input["cursor"] = cursor
        variables = {"artistId": artist_id or source.artist_id, "pageInput": page_input}
        data = _graphql(source, COLLECTIONS_QUERY, variables, cancel)
        connection = data.get("userCollections")
        if not isinstance(connection, dict) or not isinstance(connection.get("edges"), list):
            raise DownloadError(f"{source.name} 卡包列表格式已更改。")
        for edge in connection["edges"]:
            node = (edge or {}).get("node") or {}
            artist = node.get("artist") or {}
            collection_id = node.get("id")
            if not collection_id:
                continue
            collections[collection_id] = Collection(
                source=source,
                id=str(collection_id),
                title=str(node.get("title") or "未命名卡包"),
                artist_id=str(artist.get("id") or ""),
                artist=str(artist.get("displayName") or "未知艺人"),
                item_count=max(0, int(node.get("itemCount") or 0)),
                published_at_ms=_timestamp_ms(node.get("startedAt")),
                preview_uri=(node.get("thumbnail") or {}).get("mediumUri")
                or (node.get("thumbnail") or {}).get("uri"),
                artist_avatar_uri=(artist.get("avatar") or {}).get("mediumUri")
                or (artist.get("avatar") or {}).get("uri"),
            )
        if on_page:
            on_page(len(collections))
        cursor = _page_info(connection, seen_cursors)
        if cursor is None:
            return sorted(
                collections.values(),
                key=lambda c: (
                    c.artist.casefold(),
                    c.published_at_ms is None,
                    -(c.published_at_ms or 0),
                    c.title.casefold(),
                    c.id,
                ),
            )
        if not connection["edges"]:
            raise DownloadError("卡包列表还有下一页，但当前页为空。")


def get_detail_page(
    collection: Collection,
    cancel: threading.Event,
    cursor: str | None = None,
    seen_cursors: set[str] | None = None,
    limit: int = 24,
) -> DetailPage:
    """Read one public card page; the caller retains cursors between requests."""
    check_cancel(cancel)
    page_input: dict[str, object] = {"limit": limit}
    if cursor:
        page_input["cursor"] = cursor
    data = _graphql(
        collection.source,
        DETAIL_QUERY,
        {"collectionId": collection.id, "pageInput": page_input},
        cancel,
    )
    raw = data.get("collection")
    if not isinstance(raw, dict):
        raise DownloadError(f"卡包已不可用：{collection.title}")
    title = str(raw.get("title") or collection.title)
    artist_data = raw.get("artist") or {}
    connection = raw.get("collectionItems")
    if not isinstance(connection, dict) or not isinstance(connection.get("edges"), list):
        raise DownloadError(f"卡包图片列表格式已更改：{title}")
    items: dict[str, Item] = {}
    for edge in connection["edges"]:
        node = (edge or {}).get("node") or {}
        item = node.get("item") or {}
        item_id = item.get("id") or node.get("id")
        if not item_id:
            continue
        front = ((item.get("thumbnail") or {}).get("front") or {})
        back = ((item.get("thumbnail") or {}).get("back") or {})
        items[str(item_id)] = Item(
            id=str(item_id),
            title=str(item.get("title") or "未命名卡牌"),
            uri=front.get("uri"),
            small_uri=front.get("smallUri") or front.get("mediumUri") or front.get("uri"),
            medium_uri=front.get("mediumUri") or front.get("uri"),
            kind=str(item["type"]) if item.get("type") else None,
            rarity=str((item.get("rarity") or {}).get("name") or "") or None,
            back_uri=back.get("uri"),
            back_small_uri=back.get("smallUri") or back.get("mediumUri") or back.get("uri"),
            back_medium_uri=back.get("mediumUri") or back.get("uri"),
        )
    next_cursor = _page_info(connection, seen_cursors if seen_cursors is not None else set())
    if next_cursor is not None and not connection["edges"]:
        raise DownloadError(f"卡包 {title} 还有下一页，但当前页为空。")
    updated = replace(
        collection,
        title=title,
        artist_id=str(artist_data.get("id") or collection.artist_id),
        artist=str(artist_data.get("displayName") or collection.artist),
        item_count=max(0, int(raw.get("itemCount") or 0)),
        published_at_ms=_timestamp_ms(raw.get("startedAt")) or collection.published_at_ms,
    )
    cover = raw.get("thumbnail") or {}
    detail = Detail(updated, str(raw.get("description") or ""),
                    cover.get("uri") or cover.get("mediumUri"), tuple(items.values()))
    return DetailPage(detail, next_cursor)


def get_detail(collection: Collection, cancel: threading.Event) -> Detail:
    items: dict[str, Item] = {}
    seen_cursors: set[str] = set()
    cursor: str | None = None
    while True:
        page = get_detail_page(collection, cancel, cursor, seen_cursors)
        for item in page.detail.items:
            items[item.id] = item
        if page.next_cursor is None:
            return replace(page.detail, items=tuple(items.values()))
        cursor = page.next_cursor


def get_preview_bytes(uri: str, cancel: threading.Event) -> bytes:
    """Fetch a small public cover preview into memory for the GUI."""
    if urlparse(uri).scheme != "https":
        raise DownloadError("封面链接不是 HTTPS 地址。")
    check_cancel(cancel)
    request = urllib.request.Request(uri, headers={"Accept": "image/*"})
    try:
        with urllib.request.urlopen(request, timeout=15) as response:
            mime = response.headers.get_content_type().lower()
            if not mime.startswith("image/"):
                raise DownloadError("封面链接没有返回图片。")
            content = response.read(10_000_001)
    except (urllib.error.HTTPError, urllib.error.URLError, TimeoutError, socket.timeout) as exc:
        raise DownloadError(f"封面预览加载失败：{exc}") from exc
    check_cancel(cancel)
    if not content or len(content) > 10_000_000:
        raise DownloadError("封面过大或为空，无法预览。")
    return content


_INVALID_CHARS = re.compile(r'[<>:"/\\|?*\x00-\x1f]')
_RESERVED = re.compile(r"^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\..*)?$", re.I)


def safe_name(value: str, fallback: str = "未命名", limit: int = 75) -> str:
    result = _INVALID_CHARS.sub("_", value).strip().rstrip(". ")
    result = re.sub(r"\s+", " ", result)[:limit].rstrip(". ")
    if not result:
        result = fallback
    if _RESERVED.match(result):
        result = "_" + result
    return result


def _saved_variant(base: Path) -> Path | None:
    for extension in IMAGE_EXTENSIONS.values():
        candidate = base.with_name(base.name + extension)
        if candidate.is_file() and candidate.stat().st_size > 0:
            return candidate
    return None


def _download_image(uri: str, base: Path, cancel: threading.Event) -> bool:
    """Return True if saved, False if an existing image was skipped."""
    if _saved_variant(base):
        return False
    if urlparse(uri).scheme != "https":
        raise DownloadError("图片链接不是 HTTPS 地址。")
    base.parent.mkdir(parents=True, exist_ok=True)
    for attempt in range(1, 4):
        check_cancel(cancel)
        temporary: Path | None = None
        try:
            request = urllib.request.Request(uri, headers={"Accept": "image/*"})
            with urllib.request.urlopen(request, timeout=30) as response:
                mime = response.headers.get_content_type().lower()
                extension = IMAGE_EXTENSIONS.get(mime)
                if extension is None:
                    raise DownloadError(f"图片服务器返回了不支持的格式：{mime}")
                destination = base.with_name(base.name + extension)
                if destination.is_file() and destination.stat().st_size > 0:
                    return False
                temporary = destination.with_name(destination.name + ".part")
                size = 0
                with temporary.open("wb") as output:
                    while chunk := response.read(64 * 1024):
                        check_cancel(cancel)
                        output.write(chunk)
                        size += len(chunk)
                if size == 0:
                    raise DownloadError("图片服务器返回了空文件。")
                expected = response.headers.get("Content-Length")
                if expected and expected.isdigit() and size != int(expected):
                    raise DownloadError("图片下载不完整。")
            os.replace(temporary, destination)
            return True
        except Cancelled:
            raise
        except DownloadError:
            if attempt == 3:
                raise
        except (urllib.error.HTTPError, urllib.error.URLError, TimeoutError, socket.timeout, OSError) as exc:
            if attempt == 3:
                raise DownloadError(f"图片下载失败：{exc}") from exc
        finally:
            if temporary is not None:
                temporary.unlink(missing_ok=True)
        _retry_pause(attempt, cancel)
    raise AssertionError("retry loop ended unexpectedly")


def _write_description(path: Path, value: str) -> bool:
    if path.is_file():
        return False
    path.parent.mkdir(parents=True, exist_ok=True)
    temporary = path.with_name(path.name + ".part")
    try:
        temporary.write_text(value, encoding="utf-8")
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)
    return True


ProgressCallback = Callable[[str, int, int], None]

BACK_INDEX = "backs.json"
BACK_FOLDER = "卡背"


def _read_back_index(folder: Path) -> dict[str, str]:
    """Map of back-image digest to saved file name; empty when missing or damaged."""
    try:
        data = json.loads((folder / BACK_INDEX).read_text(encoding="utf-8"))
    except (OSError, ValueError):
        return {}
    backs = data.get("backs") if isinstance(data, dict) else None
    if not isinstance(backs, dict):
        return {}
    return {str(digest): str(name) for digest, name in backs.items()}


def _write_back_index(folder: Path, index: dict[str, str]) -> None:
    path = folder / BACK_INDEX
    temporary = path.with_name(path.name + ".part")
    try:
        temporary.write_text(json.dumps({"version": 1, "backs": index}, ensure_ascii=False,
                                        indent=1), encoding="utf-8")
        os.replace(temporary, path)
    finally:
        temporary.unlink(missing_ok=True)


def _move_backs(pack_folder: Path, folder: Path) -> None:
    """Move backs and backs.json that earlier versions kept in the pack folder into folder."""
    old_index = pack_folder / BACK_INDEX
    if not old_index.is_file():
        return
    moved, left = _read_back_index(folder), {}
    for key, name in _read_back_index(pack_folder).items():
        source, target = pack_folder / name, folder / name
        if not source.is_file() or key in moved:
            continue
        try:
            folder.mkdir(parents=True, exist_ok=True)
            if target.exists():
                left[key] = name
                continue
            source.rename(target)
            moved[key] = name
        except OSError:
            left[key] = name
    if moved:
        _write_back_index(folder, moved)
    if left:
        _write_back_index(pack_folder, left)  # Retried on the next download.
    else:
        old_index.unlink(missing_ok=True)


BACK_PREFIX = "back-"
_CARD_CODE = re.compile(r"(?<![A-Za-z0-9])([A-Za-z]+)(\d+)(?![A-Za-z0-9])")


def _card_parts(title: str) -> tuple[str, str, str] | None:
    """(person, code, number) of "伊達さゆり UR001【Pack】" or "【Pack】SR001"; None without a code."""
    text = re.sub(r"【[^】]*】", " ", title)
    match = _CARD_CODE.search(text)
    if match is None:
        return None
    person = " ".join(text[:match.start()].split()).strip(" -_・")
    return person, match.group(1), match.group(2)


def _back_label(members: list[Item]) -> str:
    """What sets these cards apart: person and rarity code, e.g. "伊達さゆり UR" or "UR"."""
    parts = [_card_parts(item.title) for item in members]
    if all(parts):
        people = {person for person, _, _ in parts}
        codes = list(dict.fromkeys(code for _, code, _ in parts))
        person = people.pop() if len(people) == 1 else ""
        return f"{person} {'・'.join(codes)}".strip()
    titles = list(dict.fromkeys(item.title for item in members))
    if len(titles) == 1:
        return titles[0]
    return "・".join(dict.fromkeys(item.rarity for item in members if item.rarity)) or "其他"


def _back_bases(groups: dict[str, list[Item]]) -> dict[str, str]:
    """File name stems per back design; a card's own back keeps its number when labels clash."""
    labels = {key: _back_label(members) for key, members in groups.items()}
    uses = Counter(labels.values())
    bases = {}
    for key, members in groups.items():
        label = labels[key]
        parts = _card_parts(members[0].title) if len(members) == 1 else None
        if uses[label] > 1 and parts:
            label = f"{parts[0]} {parts[1]}{parts[2]}".strip()
        bases[key] = BACK_PREFIX + safe_name(label)
    return bases


def _back_name(base: str, folder: Path, taken: set[str]) -> str:
    """The first free name for base, numbered on clashes."""
    name, number = base, 2
    while name.casefold() in taken or _saved_variant(folder / name):
        name, number = f"{base} {number}", number + 1
    taken.add(name.casefold())
    return name


def _save_backs(
    items: Iterable[Item],
    pack_folder: Path,
    cancel: threading.Event,
    progress: ProgressCallback,
    stats: DownloadStats,
    done: int,
    total: int,
) -> tuple[int, int]:
    """Save each distinct card back once, in the pack's 卡背 folder; returns (done, total).

    Backs are grouped by the bytes of their small preview (identical designs are
    identical files) and named after what sets their cards apart, e.g.
    "back-伊達さゆり UR". backs.json in the same folder remembers which designs are
    already saved so reruns and selected-card downloads never store a design twice.
    Backs from earlier versions are moved in from the pack folder and renamed.
    """
    folder = pack_folder / BACK_FOLDER
    cards = [item for item in items if item.back_uri]
    if not cards:
        return done, total
    check_cancel(cancel)
    total += 1
    progress(f"读取卡背：{len(cards)} 张卡", done, total)
    def digest(item: Item) -> str:
        uri = item.back_small_uri or item.back_medium_uri or item.back_uri
        return hashlib.md5(get_preview_bytes(uri, cancel)).hexdigest()
    try:
        with ThreadPoolExecutor(max_workers=4) as pool:
            digests = list(pool.map(digest, cards))
    except (DownloadError, OSError) as exc:
        # All or nothing, so a partial grouping never produces inconsistent names.
        stats.failed += 1
        progress(f"失败：卡背分组（{exc}）", done + 1, total)
        return done + 1, total
    groups: dict[str, list[Item]] = {}
    for item, key in zip(cards, digests):
        groups.setdefault(key, []).append(item)
    done += 1
    total += len(groups)
    _move_backs(pack_folder, folder)
    index = _read_back_index(folder)
    for key, known in list(index.items()):
        path = folder / known
        if not (path.is_file() and path.stat().st_size > 0):
            del index[key]
    taken = {Path(name).stem.casefold() for name in index.values()}
    bases = _back_bases(groups)
    for key, members in groups.items():
        check_cancel(cancel)
        if key in index:
            known = Path(index[key])
            message = f"已跳过：{known.stem}"
            if not known.stem.startswith(BACK_PREFIX):
                # Earlier versions used other names; rename instead of downloading again.
                name = _back_name(bases[key], folder, taken)
                try:
                    (folder / known).rename(folder / (name + known.suffix))
                    taken.discard(known.stem.casefold())
                    index[key] = name + known.suffix
                    _write_back_index(folder, index)
                    message = f"已重命名：{name}"
                except OSError:
                    taken.discard(name.casefold())
            stats.skipped += 1
            done += 1
            progress(message, done, total)
            continue
        name = _back_name(bases[key], folder, taken)
        try:
            saved = _download_image(members[0].back_uri, folder / name, cancel)
            stats.saved += int(saved)
            stats.skipped += int(not saved)
            message = f"{'已保存' if saved else '已跳过'}：{name}"
            path = _saved_variant(folder / name)
            if path is not None:
                index[key] = path.name
                _write_back_index(folder, index)
        except DownloadError as exc:
            stats.failed += 1
            message = f"失败：{name}（{exc}）"
        done += 1
        progress(message, done, total)
    return done, total


def _date_prefix(timestamp_ms: int | None) -> str:
    """"[250101]" for the public date in local time, as the gallery shows it."""
    if timestamp_ms is None:
        return ""
    try:
        return datetime.fromtimestamp(timestamp_ms / 1000).strftime("[%y%m%d]")
    except (OverflowError, OSError, ValueError):
        return ""


def collection_folder(output_root: Path, collection: Collection) -> Path:
    """艺人/[公开日期]卡包名."""
    return (output_root / safe_name(collection.artist)
            / (_date_prefix(collection.published_at_ms) + safe_name(collection.title)))


def _legacy_collection_folder(output_root: Path, collection: Collection) -> Path:
    return (output_root / safe_name(collection.artist)
            / f"{safe_name(collection.title)} [{safe_name(collection.id)}]")


def card_file_names(items: Iterable[Item]) -> dict[str, str]:
    """File name stems by card ID: the card title, with " (2)", " (3)" for repeats in pack order."""
    names: dict[str, str] = {}
    seen: Counter[str] = Counter()
    for item in items:
        if item.id in names:
            continue
        base = safe_name(item.title)
        seen[base.casefold()] += 1
        count = seen[base.casefold()]
        names[item.id] = base if count == 1 else f"{base} ({count})"
    return names


def _adopt_legacy_folder(output_root: Path, collection: Collection) -> None:
    """Rename a pack folder saved by earlier versions ("名称 [ID]") to the current name."""
    old, new = _legacy_collection_folder(output_root, collection), collection_folder(output_root, collection)
    if old != new and old.is_dir() and not new.exists():
        try:
            old.rename(new)
        except OSError:
            pass


def _adopt_legacy_file(folder: Path, item: Item, name: str) -> None:
    """Rename a card saved by earlier versions ("名称 [ID].jpg") so it is skipped, not refetched."""
    if _saved_variant(folder / name) is not None:
        return
    old = _saved_variant(folder / f"{safe_name(item.title)} [{safe_name(item.id)}]")
    if old is not None:
        try:
            old.rename(folder / (name + old.suffix))
        except OSError:
            pass


def download_selected_items(
    collection: Collection,
    items: Iterable[Item],
    output_root: Path,
    cancel: threading.Event,
    progress: ProgressCallback,
    context: Iterable[Item] | None = None,
) -> DownloadStats:
    """Save the requested card fronts and their distinct backs, without cover or description.

    context is the pack's cards in order (or a loaded prefix of them), so repeated
    titles get the same numbered names as in a full-pack download.
    """
    selected = list(items)
    _adopt_legacy_folder(output_root, collection)
    folder = collection_folder(output_root, collection)
    names = card_file_names([*(context or ()), *selected])
    stats = DownloadStats()
    total = len(selected)
    for done, item in enumerate(selected, 1):
        check_cancel(cancel)
        name = names[item.id]
        _adopt_legacy_file(folder, item, name)
        if not item.uri:
            stats.failed += 1
            message = f"缺少图片链接：{name}"
        else:
            try:
                saved = _download_image(item.uri, folder / name, cancel)
                stats.saved += int(saved)
                stats.skipped += int(not saved)
                message = f"{'已保存' if saved else '已跳过'}：{name}"
            except DownloadError as exc:
                stats.failed += 1
                message = f"失败：{name}（{exc}）"
        progress(message, done, total)
    _save_backs(selected, folder, cancel, progress, stats, len(selected), total)
    return stats


def download_collections(
    collections: Iterable[Collection],
    output_root: Path,
    cancel: threading.Event,
    progress: ProgressCallback,
) -> DownloadStats:
    selected = list(collections)
    total = sum(collection.item_count + 2 for collection in selected)
    completed = 0
    stats = DownloadStats()
    for collection in selected:
        check_cancel(cancel)
        progress(f"读取卡包：{collection.title}", completed, total)
        detail = get_detail(collection, cancel)
        _adopt_legacy_folder(output_root, detail.collection)
        folder = collection_folder(output_root, detail.collection)
        if _write_description(folder / "description.txt", detail.description):
            stats.saved += 1
        else:
            stats.skipped += 1
        completed += 1
        progress(f"保存描述：{detail.collection.title}", completed, total)
        names = card_file_names(detail.items)
        for item in detail.items:
            _adopt_legacy_file(folder, item, names[item.id])
        images = [("cover", detail.cover_uri)] + [
            (names[item.id], item.uri) for item in detail.items
        ]
        for name, uri in images:
            check_cancel(cancel)
            if uri:
                try:
                    saved = _download_image(uri, folder / name, cancel)
                    stats.saved += int(saved)
                    stats.skipped += int(not saved)
                    message = f"{'已保存' if saved else '已跳过'}：{name}"
                except DownloadError as exc:
                    stats.failed += 1
                    message = f"失败：{name}（{exc}）"
            else:
                stats.failed += 1
                message = f"缺少图片链接：{name}"
            completed += 1
            progress(message, completed, total)
        # Some collections contain fewer preview items than their itemCount.
        completed += max(0, collection.item_count - len(detail.items))
        completed, total = _save_backs(detail.items, folder, cancel, progress, stats,
                                       completed, total)
    return stats
