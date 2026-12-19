// App state, as GalleryViewModel.kt: artists first, each artist's packs on demand, cards page by page.
import { Api, DownloadError, Sources, isAbort } from "./api.js";
import { itemMatches, orderArtists, sortPacks } from "./catalog.js";
import { galleryPreferences } from "./preferences.js";
import { bookKey, readProgress, storageMessage } from "./draw-book.js";

export const api = new Api();

const listeners = new Set();
let pending = false;

/** Call fn after any state change (batched). Returns an unsubscribe function. */
export function subscribe(fn) {
  listeners.add(fn);
  return () => listeners.delete(fn);
}

// A timer rather than requestAnimationFrame: views also start loading (an artist's packs,
// the next card page), and that must go on in a background tab, where frames stop.
export function emit() {
  if (pending) return;
  pending = true;
  setTimeout(() => {
    pending = false;
    for (const fn of [...listeners]) fn();
  }, 0);
}

const message = (error) => (error instanceof DownloadError ? error.message : `意外错误：${error?.message ?? error}`);

export const state = {
  preferences: galleryPreferences(),
  temporaryPreferences: false,
  artists: [],
  catalogLoading: false,
  /** Source name → error message. */
  catalogErrors: new Map(),
  selectedPacks: new Map(),
  selectedItems: new Map(),
  filters: new Map(),
};

export function preferenceChanged(saved) {
  state.temporaryPreferences = !saved;
  emit();
}

// Local draw data is never mixed into the public gallery or the download queue.
export const book = { entries: new Map(), loading: false, ready: false, error: null };

export function loadBook() {
  if (book.loading) return;
  book.loading = true;
  book.error = null;
  emit();
  readProgress().then((rows) => {
    for (const row of rows) {
      if ((book.entries.get(row.key)?.total ?? 0) <= row.total) book.entries.set(row.key, row);
    }
    book.ready = true;
  }).catch((error) => {
    book.error = storageMessage(error);
  }).finally(() => {
    book.loading = false;
    emit();
  });
}

export function rememberRound(progress) {
  book.entries.set(progress.key, progress);
  emit();
}

export function drawArtists() {
  const all = new Map(state.artists.map((artist) => [artist.key, artist]));
  for (const { artist } of book.entries.values()) {
    if (!all.has(artist.key)) all.set(artist.key, artist);
  }
  return [...all.values()];
}

export function drawPacks(artistKey, online) {
  const all = new Map(online.map((pack) => [pack.id, pack]));
  for (const { artist, pack } of book.entries.values()) {
    if (artist.key === artistKey && !all.has(pack.id)) all.set(pack.id, pack);
  }
  return [...all.values()];
}

export function toggleFavorite(artistKey) {
  preferenceChanged(state.preferences.toggleFavorite(artistKey));
}

const catalog = new Map();
let packLists = new Map();
let catalogGeneration = 0;
const details = new Map();

export function refreshCatalog() {
  if (state.catalogLoading) return;
  state.catalogLoading = true;
  state.catalogErrors = new Map();
  catalogGeneration += 1;
  packLists = new Map();
  emit();
  (async () => {
    for (const source of Sources.all) {
      try {
        catalog.set(source.name, await api.listArtists(source));
        state.artists = orderArtists([...catalog.values()].flat());
      } catch (error) {
        state.catalogErrors = new Map(state.catalogErrors).set(source.name, message(error));
      }
      emit();
    }
    state.catalogLoading = false;
    emit();
  })();
}

export const artist = (key) => state.artists.find((record) => record.key === key) ?? null;

const notRequested = Object.freeze({ packs: null, loading: false, error: null });

export const packList = (artistKey) => packLists.get(artistKey) ?? notRequested;

export const pack = (artistKey, id) => packList(artistKey).packs?.find((collection) => collection.id === id) ?? null;

/** Read the artist's packs once; later visits reuse them until the list is refreshed. */
export function requestPacks(artistKey) {
  const record = artist(artistKey);
  if (!record) return;
  let list = packLists.get(artistKey);
  if (!list) {
    list = { packs: null, loading: false, error: null };
    packLists.set(artistKey, list);
  }
  if (list.loading || list.packs) return;
  list.loading = true;
  list.error = null;
  const generation = catalogGeneration;
  emit();
  api.listCollections(record.source, record.id)
    .then((rows) => {
      if (generation === catalogGeneration) list.packs = sortPacks(rows);
    })
    .catch((error) => {
      list.error = message(error);
    })
    .finally(() => {
      list.loading = false;
      emit();
    });
}

/** Cards of one pack, loaded page by page with the API cursor. */
const detailKey = (packId, owner) => owner ? bookKey(owner, packId) : packId;
export const cachedDetail = (packId, owner) => details.get(detailKey(packId, owner));

export function detailState(packId, owner) {
  let detail = cachedDetail(packId, owner);
  if (!detail) {
    detail = { header: null, items: [], cursor: null, seenCursors: new Set(), complete: false, loading: false, error: null };
    details.set(detailKey(packId, owner), detail);
  }
  return detail;
}

export function requestNextPage(collection) {
  const detail = detailState(collection.id, collection.source?.name);
  if (detail.loading || detail.complete) return;
  detail.loading = true;
  detail.error = null;
  const seen = new Set(detail.seenCursors);
  emit();
  api.detailPage(collection, detail.cursor, seen, 24)
    .then((page) => {
      detail.header = page.detail;
      detail.cursor = page.nextCursor;
      detail.seenCursors = seen;
      detail.complete = page.nextCursor == null;
      const positions = new Map(detail.items.map((item, index) => [item.id, index]));
      for (const item of page.detail.items) {
        const index = positions.get(item.id);
        if (index != null) detail.items[index] = item;
        else detail.items.push(item);
      }
    })
    .catch((error) => {
      if (!isAbort(error)) detail.error = message(error);
    })
    .finally(() => {
      detail.loading = false;
      emit();
    });
}

export const filterOf = (packId) => state.filters.get(packId) ?? { kind: null, rarity: null };

export function setFilter(packId, filter) {
  state.filters.set(packId, filter);
  emit();
}

export function visibleItems(packId, owner) {
  const filter = filterOf(packId);
  return detailState(packId, owner).items.filter((item) => itemMatches(item, filter.kind, filter.rarity));
}

function toggle(map, key, id) {
  const current = new Set(map.get(key) ?? []);
  if (current.has(id)) current.delete(id);
  else current.add(id);
  map.set(key, current);
  emit();
}

export const togglePack = (artistKey, packId) => toggle(state.selectedPacks, artistKey, packId);
export const toggleItem = (packId, itemId) => toggle(state.selectedItems, packId, itemId);
export const selectedPacks = (artistKey) => state.selectedPacks.get(artistKey) ?? new Set();
export const selectedItems = (packId) => state.selectedItems.get(packId) ?? new Set();

export function clearSelectedPacks(artistKey) {
  if (state.selectedPacks.delete(artistKey)) emit();
}

export function clearSelectedItems(packId) {
  if (state.selectedItems.delete(packId)) emit();
}
