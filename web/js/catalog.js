// Artist ordering, pack sorting and card filters, as in Catalog.kt.

export const PEYTON_ID = "qR6FpI2MuESuYgcuyjQlfn5Bjlw2";

/** One record per artist; ペイトン尚未, LIELLA and LIYUU lead, the rest by name. */
export function orderArtists(artists) {
  const records = new Map();
  for (const artist of artists) {
    const sourceName = artist.source.name;
    const name = sourceName === "Liella" ? "LIELLA" : sourceName === "Liyuu" ? "LIYUU" : artist.name;
    const key = `${sourceName}:${artist.id}`;
    if (!records.has(key)) {
      records.set(key, { key, source: artist.source, id: artist.id, name, avatarUri: artist.avatarUri ?? null });
    }
  }
  const rank = (artist) => {
    if (artist.source.name === "DiiCa" && artist.id === PEYTON_ID) return 0;
    if (artist.source.name === "Liella") return 1;
    if (artist.source.name === "Liyuu") return 2;
    return 3;
  };
  return [...records.values()].sort((a, b) =>
    rank(a) - rank(b) || (rank(a) < 3 ? 0 : compareText(a.name.toLowerCase(), b.name.toLowerCase())));
}

// Accept either keyboard width and names entered with or without spaces.
const searchText = (value) => value.normalize("NFKC").toLowerCase().replace(/\s+/gu, "");

export function filterArtists(artists, query) {
  const term = searchText(query);
  return term ? artists.filter(({ name }) => searchText(name).includes(term)) : artists;
}

export function artistResults(artists, query, preferences) {
  const all = filterArtists(artists, query);
  return { all, favorites: all.filter(({ key }) => preferences.isFavorite(key)) };
}

/** Newest public date first; undated packs last. */
export function sortPacks(packs) {
  return [...packs].sort((a, b) =>
    (a.publishedAtMs == null) - (b.publishedAtMs == null)
    || (b.publishedAtMs ?? 0) - (a.publishedAtMs ?? 0)
    || compareText(a.title.toLowerCase(), b.title.toLowerCase())
    || compareText(a.id, b.id));
}

/** Code-point order, like Kotlin's and Python's string comparison. */
export function compareText(a, b) {
  return a < b ? -1 : a > b ? 1 : 0;
}

export const KIND_LABELS = { video: "视频", audio: "音频" };

const RARITY_ORDER = ["リミテッド", "Limited", "ウルトラレア", "Ultra Rare", "スーパーレア",
  "Super Rare", "レア", "Rare", "ノーマル", "Normal"];

const TIERS = new Map([
  ["リミテッド", "limited"], ["limited", "limited"], ["lr", "limited"], ["l", "limited"], ["lim", "limited"],
  ["ウルトラレア", "ultra"], ["ultra rare", "ultra"], ["ur", "ultra"],
  ["スーパーレア", "super"], ["super rare", "super"], ["sr", "super"], ["ssr", "super"],
  ["レア", "rare"], ["rare", "rare"], ["r", "rare"],
]);

export function rarityTier(name) {
  if (typeof name !== "string") return "normal";
  return TIERS.get(name.normalize("NFKC").trim().toLowerCase()) ?? "normal";
}

/** Distinct rarity names, rarest first; unknown names keep their first-seen order. */
export function orderRarities(names) {
  const seen = [...new Set([...names].filter(Boolean))];
  return [...RARITY_ORDER.filter((name) => seen.includes(name)), ...seen.filter((name) => !RARITY_ORDER.includes(name))];
}

export function itemMatches(item, kind, rarity) {
  return (kind == null || item.kind === kind) && (rarity == null || item.rarity === rarity);
}

const pad = (number) => String(number).padStart(2, "0");

export function formatPublicDate(timestampMs) {
  if (timestampMs == null) return "—";
  const date = new Date(timestampMs);
  if (Number.isNaN(date.getTime())) return "—";
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} `
    + `${pad(date.getHours())}:${pad(date.getMinutes())}`;
}
