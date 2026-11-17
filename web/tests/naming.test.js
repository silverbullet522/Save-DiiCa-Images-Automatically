import { orderArtists, orderRarities, sortPacks, itemMatches, formatPublicDate, PEYTON_ID } from "../js/catalog.js";
import { Sources } from "../js/api.js";
import { backBases, cardFileNames, cardParts, collectionPath, safeName } from "../js/naming.js";
import { assertEqual, assertTrue, test } from "./harness.js";

const localMs = (year, month, day) => new Date(year, month - 1, day, 12, 0).getTime();
const item = (id, title, rarity = "スーパーレア", extra = {}) => ({ id, title, uri: null, rarity, ...extra });

test("artist priority and pack dates", () => {
  const artists = orderArtists([
    { source: Sources.DiiCa, id: "z", name: "Zeta" },
    { source: Sources.Liella, id: Sources.Liella.artistId, name: "Liella! Collection" },
    { source: Sources.DiiCa, id: PEYTON_ID, name: "ペイトン尚未", avatarUri: "https://example.org/avatar" },
    { source: Sources.Liyuu, id: Sources.Liyuu.artistId, name: "Liyuu" },
    { source: Sources.DiiCa, id: "a", name: "alpha" },
    { source: Sources.DiiCa, id: "z", name: "Zeta" },
  ]);
  assertEqual(artists.map((artist) => artist.name), ["ペイトン尚未", "LIELLA", "LIYUU", "alpha", "Zeta"]);
  assertEqual(artists[0].key, `DiiCa:${PEYTON_ID}`);
  assertEqual(artists[0].avatarUri, "https://example.org/avatar");
  const pack = (id, date) => ({ source: Sources.DiiCa, id, title: id, artistId: "a", artist: "alpha", itemCount: 1, publishedAtMs: date });
  assertEqual(sortPacks([pack("undated", null), pack("old", 1000), pack("new", 3000)]).map((p) => p.id), ["new", "old", "undated"]);
});

test("rarities are ordered rarest first and filters match", () => {
  assertEqual(orderRarities(["ノーマル", "レア", null, "リミテッド", "Special", "レア"]), ["リミテッド", "レア", "ノーマル", "Special"]);
  const video = { id: "v", title: "SR001", uri: null, kind: "video", rarity: "スーパーレア" };
  assertTrue(itemMatches(video, null, null));
  assertTrue(itemMatches(video, "video", "スーパーレア"));
  assertTrue(!itemMatches(video, "audio", null));
  assertTrue(!itemMatches(video, null, "リミテッド"));
  assertEqual(formatPublicDate(null), "—");
  assertEqual(formatPublicDate(new Date(2026, 8, 23, 9, 0).getTime()), "2026-09-23 09:00");
});

test("windows names are safe", () => {
  assertEqual(safeName("CON"), "_CON");
  assertEqual(safeName("Live: 2026 / Pack?."), "Live_ 2026 _ Pack_");
  assertEqual(safeName("  ..  "), "未命名");
  // Unicode spaces collapse like Python's \s (ideographic and no-break spaces).
  assertEqual(safeName("夏　 Pack"), "夏 Pack");
  // The limit counts code points, as Python slices strings.
  assertEqual(safeName("😀".repeat(80)), "😀".repeat(75));
  assertEqual(safeName("a".repeat(74) + ". b"), "a".repeat(74));
});

test("full-width digits count as card numbers", () => {
  assertEqual(cardParts("Liyuu SR００１"), { person: "Liyuu", code: "SR", number: "００１" });
});

test("pack folder is public date and title", () => {
  const pack = { source: Sources.DiiCa, id: "pack-id", title: "ペイトン尚未バースデーパーティー2024「ミラクル」Pack",
    artistId: "a", artist: "ペイトン尚未", itemCount: 1, publishedAtMs: localMs(2025, 1, 1) };
  assertEqual(collectionPath(pack), ["ペイトン尚未", "[250101]ペイトン尚未バースデーパーティー2024「ミラクル」Pack"]);
  assertEqual(collectionPath({ ...pack, title: "Pack", artist: "Artist", publishedAtMs: null }), ["Artist", "Pack"]);
});

test("repeated card titles are numbered in pack order", () => {
  const cards = [item("a", "SR001"), item("b", "N001"), item("c", "SR001"), item("d", "sr001")];
  assertEqual(cardFileNames(cards), new Map([["a", "SR001"], ["b", "N001"], ["c", "SR001 (2)"], ["d", "sr001 (3)"]]));
});

test("card titles split into person, code and number", () => {
  assertEqual(cardParts("伊達さゆり UR001【Liella!ユニットライブ＆ファンミーティングツアー心・技・体！極上大冒険!! Pack】"),
    { person: "伊達さゆり", code: "UR", number: "001" });
  assertEqual(cardParts("【Liella! Pack】Liyuu SR002"), { person: "Liyuu", code: "SR", number: "002" });
  assertEqual(cardParts("Limited001"), { person: "", code: "Limited", number: "001" });
  assertEqual(cardParts("【4_17(金)限定】『日本武道館』限定カード"), null);
  assertEqual(cardParts("Liyuu 5th Anniversary"), null);
  assertEqual(cardParts("xSR001"), { person: "", code: "xSR", number: "001" });
});

test("back names follow person and rarity code", () => {
  assertEqual(backBases(new Map([
    ["gold", [item("a", "伊達さゆり SR001【Pack】"), item("b", "伊達さゆり SR002【Pack】")]],
    ["photo", [item("c", "【Pack】ペイトン尚未 UR001", "ウルトラレア")]],
  ])), new Map([["gold", "back-伊達さゆり SR"], ["photo", "back-ペイトン尚未 UR"]]));
  assertEqual(backBases(new Map([
    ["u", [item("a", "UR001")]],
    ["n", [item("b", "結那 N001【P】"), item("c", "伊達さゆり N002【P】")]],
    ["r", [item("d", "Liyuu R001"), item("e", "Liyuu R002")]],
  ])), new Map([["u", "back-UR"], ["n", "back-N"], ["r", "back-Liyuu R"]]));
});

test("clashing back labels keep the card number", () => {
  assertEqual(backBases(new Map([
    ["one", [item("a", "伊達さゆり UR001")]],
    ["two", [item("b", "伊達さゆり UR002")]],
    ["gold", [item("c", "SR001"), item("d", "SR002")]],
    ["silver", [item("e", "SR003"), item("f", "SR004")]],
  ])), new Map([["one", "back-伊達さゆり UR001"], ["two", "back-伊達さゆり UR002"], ["gold", "back-SR"], ["silver", "back-SR"]]));
});

test("titles without a code use the card title", () => {
  assertEqual(backBases(new Map([["a", [item("a", "【4_17(金)限定】『日本武道館』限定カード")]]])).get("a"),
    "back-【4_17(金)限定】『日本武道館』限定カード");
  assertEqual(backBases(new Map([["a", [item("a", "Special A", "レア"), item("b", "Special B", "ノーマル")]]])).get("a"),
    "back-レア・ノーマル");
});
