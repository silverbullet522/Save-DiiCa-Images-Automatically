import { filterArtists } from "../js/catalog.js";
import { previewMetrics } from "../js/views/preview.js";
import { clearSelectedItems, clearSelectedPacks, selectedItems, selectedPacks, toggleItem, togglePack } from "../js/state.js";
import { assertEqual, assertTrue, test } from "./harness.js";

const artists = [{ name: "ペイトン 尚未" }, { name: "LIELLA" }, { name: "Ｌｉｙｕｕ" }];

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
