import { artistResults, filterArtists, rarityTier } from "../js/catalog.js";
import { galleryPreferences } from "../js/preferences.js";
import { previewMetrics } from "../js/views/preview.js";
import { clearSelectedItems, clearSelectedPacks, selectedItems, selectedPacks, toggleItem, togglePack } from "../js/state.js";
import { assertEqual, assertTrue, test } from "./harness.js";

const artists = [{ name: "ペイトン 尚未" }, { name: "LIELLA" }, { name: "Ｌｉｙｕｕ" }];

function memorySettings(seed = {}) {
  const values = new Map(Object.entries(seed));
  return {
    getItem: (key) => values.get(key) ?? null,
    setItem: (key, value) => values.set(key, value),
  };
}

test("new profiles follow the system, a chosen theme and layout survive reopening", () => {
  const storage = memorySettings();
  const first = galleryPreferences(storage);
  assertEqual(first.theme, "system");
  assertEqual(first.layout, "grid");
  assertEqual(first.resolvedTheme(false), "light");
  assertEqual(first.resolvedTheme(true), "dark");
  assertTrue(first.setLayout("list"));
  assertTrue(first.setTheme("dark"));
  const second = galleryPreferences(storage);
  assertEqual(second.layout, "list");
  assertEqual(second.resolvedTheme(false), "dark");
  second.setTheme("light");
  assertEqual(second.resolvedTheme(true), "light");
  second.setTheme("system");
  assertEqual(galleryPreferences(storage).resolvedTheme(true), "dark");
});

test("favorites use source and artist ID, work with search and survive a partial refresh", () => {
  const storage = memorySettings();
  const preferences = galleryPreferences(storage);
  const catalog = [
    { key: "DiiCa:x", name: "Ｌｉｖｅ" },
    { key: "Liella:x", name: "LIELLA" },
    { key: "Liyuu:y", name: "LIYUU" },
  ];
  preferences.toggleFavorite("Liyuu:y");
  preferences.toggleFavorite("DiiCa:x");
  assertEqual(artistResults(catalog.slice(0, 2), "", preferences).favorites, [catalog[0]]);
  assertEqual(preferences.favoriteCount, 2);
  const reloaded = galleryPreferences(storage);
  assertEqual(artistResults(catalog, "Ｌ i", reloaded), { all: catalog, favorites: [catalog[0], catalog[2]] });
  assertEqual(artistResults(catalog, "EL", reloaded), { all: [catalog[1]], favorites: [] });
  reloaded.toggleFavorite("DiiCa:x");
  assertEqual(artistResults(catalog, "", galleryPreferences(storage)).favorites, [catalog[2]]);
});

test("damaged preferences fall back independently and invalid values are ignored", () => {
  const storage = memorySettings({ "diica.theme": "dark", "diica.layout": "unknown", "diica.favorites": "{" });
  const preferences = galleryPreferences(storage);
  assertEqual(preferences.layout, "grid");
  assertTrue(!preferences.isFavorite("DiiCa:x"));
  assertTrue(!preferences.setTheme("invalid"));
  assertEqual(preferences.theme, "dark");
  storage.setItem("diica.favorites", JSON.stringify([1, null, "", "DiiCa:x"]));
  const recovered = galleryPreferences(storage);
  assertTrue(recovered.isFavorite("DiiCa:x"));
  assertTrue(!recovered.isFavorite(1));
  assertTrue(!recovered.isFavorite(""));
});

test("when storage is unavailable changes still apply for the current session", () => {
  const unavailable = () => { throw new Error("storage disabled"); };
  const preferences = galleryPreferences({ getItem: unavailable, setItem: unavailable });
  assertTrue(!preferences.setTheme("light"));
  assertTrue(!preferences.setLayout("list"));
  assertTrue(!preferences.toggleFavorite("DiiCa:x"));
  assertEqual(preferences.resolvedTheme(true), "light");
  assertEqual(preferences.layout, "list");
  assertTrue(preferences.isFavorite("DiiCa:x"));
});

test("localized rarity names and short codes share badge colors", () => {
  const names = ["リミテッド", "Limited", "ウルトラレア", "ＵＲ", "Super Rare", "スーパーレア", "レア", "R", "Normal", "Unknown", null];
  assertEqual(names.map(rarityTier), ["limited", "limited", "ultra", "ultra", "super", "super", "rare", "rare", "normal", "normal", "normal"]);
});

test("rotating a portrait card refits it to a wide preview and updates pan limits", () => {
  const image = { w: 600, h: 900 };
  const wide = { width: 800, height: 500 };
  assertEqual(previewMetrics(image, 0, wide), { fit: 500 / 900, limitX: 0, limitY: 200 });
  assertEqual(previewMetrics(image, 1, wide), { fit: 500 / 600, limitX: 50, limitY: 50 });
  assertEqual(previewMetrics(image, 3, wide, 2), { fit: 500 / 600, limitX: 500, limitY: 350 });
  assertEqual(image, { w: 600, h: 900 });
});

test("a rotated card fits a narrow screen without drift over repeated turns", () => {
  const image = { w: 600, h: 900 };
  const narrow = { width: 360, height: 640 };
  for (let turns = 0; turns <= 4; turns++) {
    const fit = turns % 2 ? 0.4 : 0.6;
    assertEqual(previewMetrics(image, turns, narrow, fit), { fit, limitX: 0, limitY: 0 });
  }
});

test("artist search normalizes width, case and spacing in names and queries", () => {
  assertEqual(filterArtists(artists, "  ｌＩ "), artists.slice(1));
  assertEqual(filterArtists(artists, "li yUu"), [artists[2]]);
  assertEqual(filterArtists(artists, "ﾍﾟｲﾄﾝ尚未"), [artists[0]]);
});

test("artist search preserves catalog order and can be cleared after no matches", () => {
  assertEqual(filterArtists(artists, "missing"), []);
  assertTrue(filterArtists(artists, "　 ") === artists);
  assertEqual(filterArtists(artists, ""), [{ name: "ペイトン 尚未" }, { name: "LIELLA" }, { name: "Ｌｉｙｕｕ" }]);
});

test("clearing selections affects only the current artist or pack", () => {
  togglePack("a", "a1");
  togglePack("b", "b1");
  toggleItem("a1", "c1");
  toggleItem("a1", "c2");
  toggleItem("b1", "c3");
  clearSelectedPacks("a");
  assertEqual(selectedPacks("a").size, 0);
  assertTrue(selectedPacks("b").has("b1"));
  assertEqual(selectedItems("a1").size, 2);
  clearSelectedItems("a1");
  assertEqual(selectedItems("a1").size, 0);
  assertTrue(selectedItems("b1").has("c3"));
  clearSelectedPacks("b");
  clearSelectedItems("b1");
});
