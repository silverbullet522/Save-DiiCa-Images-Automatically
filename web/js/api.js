// The public GraphQL API: paging, retries and the error messages of the desktop app (Api.kt).

export const DIICA_ENDPOINT = "https://diica.api.utoniq.com/graphql";
export const UTONIQ_ENDPOINT = "https://api.utoniq.com/graphql";

export const Sources = {
  // Sent as x-utoniq-application-key, as the official app does. Without it the DiiCa
  // API answers with an old 2020-2022 data set instead of the current collections.
  DiiCa: { name: "DiiCa", endpoint: DIICA_ENDPOINT, artistId: null, applicationKey: "diica" },
  Liella: { name: "Liella", endpoint: UTONIQ_ENDPOINT, artistId: "jqC953f59ThhTrHQN1D7yVyATII2", applicationKey: null },
  Liyuu: { name: "Liyuu", endpoint: UTONIQ_ENDPOINT, artistId: "WtykYOWcQXgrmMokHJPtZy6Z3Hf1", applicationKey: null },
};
Sources.all = [Sources.DiiCa, Sources.Liella, Sources.Liyuu];

export const COLLECTIONS_QUERY = `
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
`;

/** The artists the official DiiCa app lists on its home screen. */
export const ORGANIZATION_ARTISTS_QUERY = "query OrganizationArtists { organization { topDisplayArtistIds } }";

const ARTIST_FIELDS = "id displayName avatar { mediumUri uri }";

export const DETAIL_QUERY = `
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
`;

const RETRY_CODES = new Set([429, 500, 502, 503, 504]);
export const PREVIEW_LIMIT = 10_000_000;

/** An API, data, or image error suitable for display to the user. */
export class DownloadError extends Error {
  constructor(message, options) {
    super(message, options);
    this.name = "DownloadError";
  }
}

export const isAbort = (error) => error?.name === "AbortError";

export function describe(error) {
  if (typeof navigator !== "undefined" && navigator.onLine === false) return "网络已断开";
  return error?.message || String(error);
}

/** Resolves after ms, or rejects with an AbortError when signal fires. */
export function sleep(ms, signal) {
  return new Promise((resolve, reject) => {
    if (signal?.aborted) return reject(signal.reason ?? new DOMException("Aborted", "AbortError"));
    const timer = setTimeout(() => {
      signal?.removeEventListener("abort", stop);
      resolve();
    }, ms);
    const stop = () => {
      clearTimeout(timer);
      reject(signal.reason ?? new DOMException("Aborted", "AbortError"));
    };
    signal?.addEventListener("abort", stop, { once: true });
  });
}

export function throwIfAborted(signal) {
  if (signal?.aborted) throw signal.reason ?? new DOMException("Aborted", "AbortError");
}

const GCS_PREFIX = "https://storage.googleapis.com/utoniq.appspot.com/";

/**
 * The byte-identical original through ImageKit, which allows cross-origin reads; the
 * signed storage.googleapis.com links do not. Other links are returned unchanged.
 */
export function originalUrl(uri) {
  if (typeof uri !== "string" || !uri.startsWith(GCS_PREFIX)) return uri;
  const path = uri.slice(GCS_PREFIX.length).split(/[?#]/)[0];
  return `https://ik.imagekit.io/utoniq/${path}?tr=orig-true`;
}

export function mimeOf(response) {
  return (response.headers.get("Content-Type") ?? "").split(";")[0].trim().toLowerCase();
}

const obj = (value, key) => {
  const child = value?.[key];
  return child && typeof child === "object" && !Array.isArray(child) ? child : null;
};

/** A non-empty text value (numbers are accepted, as Python's str() would). */
export function text(value, key) {
  const child = value?.[key];
  if (typeof child === "string") return child || null;
  if (typeof child === "number" && Number.isFinite(child)) return String(child);
  return null;
}

function count(value, key) {
  const child = value?.[key];
  const number = typeof child === "number" ? child : typeof child === "string" ? Number(child.trim()) : 0;
  if (!Number.isFinite(number)) return 0;
  return Math.min(Math.max(Math.trunc(number), 0), 2147483647);
}

export function timestampMs(value) {
  let number = null;
  if (typeof value === "number") number = value;
  else if (typeof value === "string" && /^\s*-?\d+(\.\d+)?\s*$/.test(value)) number = Number(value);
  if (number == null || !Number.isFinite(number)) return null;
  number = Math.trunc(number);
  return number > 0 ? number : null;
}

function pageInfo(connection, seen) {
  const page = obj(connection, "pageInfo");
  if (!page) throw new DownloadError("接口没有返回分页信息。");
  if (page.hasNextPage !== true) return null;
  const cursor = text(page, "endCursor");
  if (cursor == null || seen.has(cursor)) throw new DownloadError("接口返回了重复或无效的分页游标，已停止以免循环。");
  seen.add(cursor);
  return cursor;
}

export class Api {
  /**
   * fetch: the network function (tests pass a fake); pause: the wait between retries.
   */
  constructor({ fetch = (...args) => globalThis.fetch(...args), pause = (attempt, signal) => sleep(attempt * 1000, signal) } = {}) {
    this.fetch = fetch;
    this.pause = pause;
  }

  async graphql(source, query, variables, signal) {
    const headers = { "Content-Type": "application/json", Accept: "application/json" };
    if (source.applicationKey) headers["x-utoniq-application-key"] = source.applicationKey;
    const body = JSON.stringify({ query, variables });
    let content = null;
    for (let attempt = 1; attempt <= 3; attempt++) {
      throwIfAborted(signal);
      try {
        const response = await this.fetch(source.endpoint, { method: "POST", headers, body, signal });
        if (response.status === 401 || response.status === 403) {
          throw new DownloadError("公开接口要求登录或访问规则已更改。");
        }
        if (response.ok) {
          content = await response.text();
        } else if (!RETRY_CODES.has(response.status) || attempt === 3) {
          throw new DownloadError(`接口请求失败：HTTP ${response.status}`);
        }
      } catch (error) {
        if (error instanceof DownloadError || isAbort(error)) throw error;
        if (attempt === 3) throw new DownloadError(`无法连接 ${source.name} 接口：${describe(error)}`, { cause: error });
      }
      if (content != null) break;
      await this.pause(attempt, signal);
    }
    let root;
    try {
      root = JSON.parse(content);
    } catch (error) {
      throw new DownloadError(`${source.name} 接口返回了无法解析的数据。`, { cause: error });
    }
    if (!root || typeof root !== "object" || Array.isArray(root)) {
      throw new DownloadError(`${source.name} 接口返回格式不正确。`);
    }
    if (Array.isArray(root.errors) && root.errors.length > 0) {
      const message = text(root.errors[0], "message") ?? "未知错误";
      throw new DownloadError(`${source.name} 接口错误：${message.slice(0, 160)}`);
    }
    const data = obj(root, "data");
    if (!data) throw new DownloadError(`${source.name} 接口没有返回数据。`);
    return data;
  }

  /**
   * The artists a source shows: DiiCa's official home list, or a source's single artist.
   * Names and avatars come from batches of aliased artist(id) lookups; an ID the server
   * no longer knows (a removed artist) comes back null and is left out.
   */
  async listArtists(source, signal) {
    let ids;
    if (source.artistId) {
      ids = [source.artistId];
    } else {
      const data = await this.graphql(source, ORGANIZATION_ARTISTS_QUERY, {}, signal);
      const listed = obj(data, "organization")?.topDisplayArtistIds;
      if (!Array.isArray(listed)) throw new DownloadError(`${source.name} 艺人列表格式已更改。`);
      ids = [...new Set(listed.filter((id) => (typeof id === "string" && id) || typeof id === "number").map(String))];
    }
    const artists = [];
    for (let offset = 0; offset < ids.length; offset += 20) {
      const batch = ids.slice(offset, offset + 20);
      const declarations = batch.map((_, index) => `$a${index}: ID!`).join(", ");
      const fields = batch.map((_, index) => `a${index}: artist(id: $a${index}) { ${ARTIST_FIELDS} }`).join(" ");
      const variables = Object.fromEntries(batch.map((id, index) => [`a${index}`, id]));
      const data = await this.graphql(source, `query PublicArtists(${declarations}) { ${fields} }`, variables, signal);
      batch.forEach((id, index) => {
        const node = obj(data, `a${index}`);
        if (!node) return;
        const avatar = obj(node, "avatar");
        artists.push({ source, id, name: text(node, "displayName") ?? "未知艺人",
          avatarUri: text(avatar, "mediumUri") ?? text(avatar, "uri") });
      });
    }
    return artists;
  }

  /** Public collections of one artist (artistId, by default the source's), or all of them. */
  async listCollections(source, artistId = source.artistId, signal) {
    const collections = new Map();
    const seen = new Set();
    let cursor = null;
    for (;;) {
      throwIfAborted(signal);
      const pageInput = { limit: 20 };
      if (cursor != null) pageInput.cursor = cursor;
      const data = await this.graphql(source, COLLECTIONS_QUERY, { artistId: artistId ?? null, pageInput }, signal);
      const connection = obj(data, "userCollections");
      const edges = connection?.edges;
      if (!connection || !Array.isArray(edges)) throw new DownloadError(`${source.name} 卡包列表格式已更改。`);
      for (const edge of edges) {
        const node = obj(edge, "node");
        const id = text(node, "id");
        if (id == null) continue;
        const artist = obj(node, "artist");
        const thumbnail = obj(node, "thumbnail");
        const avatar = obj(artist, "avatar");
        collections.set(id, {
          source,
          id,
          title: text(node, "title") ?? "未命名卡包",
          artistId: text(artist, "id") ?? "",
          artist: text(artist, "displayName") ?? "未知艺人",
          itemCount: count(node, "itemCount"),
          publishedAtMs: timestampMs(node?.startedAt),
          previewUri: text(thumbnail, "mediumUri") ?? text(thumbnail, "uri"),
          artistAvatarUri: text(avatar, "mediumUri") ?? text(avatar, "uri"),
        });
      }
      cursor = pageInfo(connection, seen);
      if (cursor == null) {
        return [...collections.values()].sort((a, b) => {
          const left = a.artist.toLowerCase(), right = b.artist.toLowerCase();
          return (left < right ? -1 : left > right ? 1 : 0)
            || (a.publishedAtMs == null) - (b.publishedAtMs == null)
            || (b.publishedAtMs ?? 0) - (a.publishedAtMs ?? 0)
            || (a.title.toLowerCase() < b.title.toLowerCase() ? -1 : a.title.toLowerCase() > b.title.toLowerCase() ? 1 : 0)
            || (a.id < b.id ? -1 : a.id > b.id ? 1 : 0);
        });
      }
      if (edges.length === 0) throw new DownloadError("卡包列表还有下一页，但当前页为空。");
    }
  }

  /** One public card page; the caller keeps cursors between requests. */
  async detailPage(collection, cursor = null, seenCursors = new Set(), limit = 24, signal) {
    throwIfAborted(signal);
    const pageInput = { limit };
    if (cursor != null) pageInput.cursor = cursor;
    const data = await this.graphql(collection.source, DETAIL_QUERY, { collectionId: collection.id, pageInput }, signal);
    const raw = obj(data, "collection");
    if (!raw) throw new DownloadError(`卡包已不可用：${collection.title}`);
    const title = text(raw, "title") ?? collection.title;
    const artist = obj(raw, "artist");
    const connection = obj(raw, "collectionItems");
    const edges = connection?.edges;
    if (!connection || !Array.isArray(edges)) throw new DownloadError(`卡包图片列表格式已更改：${title}`);
    const items = new Map();
    for (const edge of edges) {
      const node = obj(edge, "node");
      const item = obj(node, "item");
      const id = text(item, "id") ?? text(node, "id");
      if (id == null) continue;
      const thumbnail = obj(item, "thumbnail");
      const front = obj(thumbnail, "front");
      const back = obj(thumbnail, "back");
      items.set(id, {
        id,
        title: text(item, "title") ?? "未命名卡牌",
        uri: text(front, "uri"),
        smallUri: text(front, "smallUri") ?? text(front, "mediumUri") ?? text(front, "uri"),
        mediumUri: text(front, "mediumUri") ?? text(front, "uri"),
        kind: text(item, "type"),
        rarity: text(obj(item, "rarity"), "name"),
        backUri: text(back, "uri"),
        backSmallUri: text(back, "smallUri") ?? text(back, "mediumUri") ?? text(back, "uri"),
        backMediumUri: text(back, "mediumUri") ?? text(back, "uri"),
      });
    }
    const nextCursor = pageInfo(connection, seenCursors);
    if (nextCursor != null && edges.length === 0) throw new DownloadError(`卡包 ${title} 还有下一页，但当前页为空。`);
    const updated = {
      ...collection,
      title,
      artistId: text(artist, "id") ?? collection.artistId,
      artist: text(artist, "displayName") ?? collection.artist,
      itemCount: count(raw, "itemCount"),
      publishedAtMs: timestampMs(raw.startedAt) ?? collection.publishedAtMs ?? null,
    };
    const cover = obj(raw, "thumbnail");
    return {
      detail: {
        collection: updated,
        description: text(raw, "description") ?? "",
        coverUri: text(cover, "uri") ?? text(cover, "mediumUri"),
        items: [...items.values()],
      },
      nextCursor,
    };
  }

  /** All pages of a collection. */
  async detail(collection, signal) {
    const items = new Map();
    const seen = new Set();
    let cursor = null;
    for (;;) {
      const page = await this.detailPage(collection, cursor, seen, 24, signal);
      for (const item of page.detail.items) items.set(item.id, item);
      cursor = page.nextCursor;
      if (cursor == null) return { ...page.detail, items: [...items.values()] };
    }
  }

  /** A small public image read into memory (used to group identical card backs). */
  async previewBytes(uri, signal) {
    if (typeof uri !== "string" || !uri.startsWith("https://")) throw new DownloadError("封面链接不是 HTTPS 地址。");
    throwIfAborted(signal);
    let content;
    try {
      const response = await this.fetch(uri, { headers: { Accept: "image/*" }, signal });
      if (!response.ok) throw new Error(`HTTP ${response.status}`);
      if (!mimeOf(response).startsWith("image/")) throw new DownloadError("封面链接没有返回图片。");
      content = new Uint8Array(await response.arrayBuffer());
    } catch (error) {
      if (error instanceof DownloadError || isAbort(error)) throw error;
      throw new DownloadError(`封面预览加载失败：${describe(error)}`, { cause: error });
    }
    throwIfAborted(signal);
    if (content.length === 0 || content.length > PREVIEW_LIMIT) throw new DownloadError("封面过大或为空，无法预览。");
    return content;
  }
}
