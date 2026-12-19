import { rarityTier } from "../js/catalog.js";
import { buildPool, drawCards, drawSession, previewSlots } from "../js/draw.js";
import { api, detailState, requestNextPage, setFilter, subscribe, visibleItems } from "../js/state.js";
import { assertEqual, assertTrue, test } from "./harness.js";

const ready = (...items) => buildPool({ items, complete: true });
const cards = ["Limited", "UR", "SR", "R", "N"].map((rarity, id) => ({ id: String(id), rarity }));
const sequence = (...numbers) => () => numbers.shift();
const pull = (pool, tier, index = 0) => drawCards(pool, drawSession(), 1, sequence(tier, index))[0];

test("the simulator accepts localized names, case and full-width codes", () => {
  const aliases = [
    ["limited", ["リミテッド", "Limited", "Ｌ", "lim", " LR "]],
    ["ultra", ["ウルトラレア", " Ultra Rare ", "ur"]],
    ["super", ["スーパーレア", "Super Rare", "SR", " ＳＳＲ "]],
    ["rare", ["レア", "rare", "R"]],
    ["normal", ["Normal", "ノーマル", "N", "?", null, undefined, "", 3]],
  ];
  for (const [expected, names] of aliases) {
    for (const value of names) assertEqual(rarityTier(value), expected);
  }
});

test("empty and unknown rarity fields stay N even on a Limited or UR-titled card", () => {
  const pool = ready({ id: "a", title: "Limited" }, { id: "b", title: "UR", rarity: "unknown" });
  assertEqual(pool.tiers.map((level) => [level.code, level.probability, level.cards.length]), [["N", 1, 2]]);
});

test("only complete successful pools can draw, and empty ones never update the session", () => {
  const session = drawSession();
  for (const fields of [{ complete: false }, { cursor: "next" }, { loading: true }, { error: "timeout" }]) {
    const pool = buildPool({ complete: true, items: cards, ...fields });
    assertEqual(pool, null);
    assertEqual(drawCards(pool, session, 1), []);
  }
  assertEqual(drawCards(ready({ id: "" }, { id: null }, {}), session, 10), []);
  assertEqual(session, drawSession());
});

test("all five weights apply independently of the number of cards in a tier", () => {
  const pool = ready(...cards, { id: "extra", rarity: "UR" });
  assertEqual(pool.tiers.map(({ code, probability }) => [code, probability]),
    [["Limited", .01], ["UR", .03], ["SR", .12], ["R", .29], ["N", .55]]);
  const counts = {};
  for (let i = 0; i < 100; i++) {
    const { code } = pull(pool, (i + .5) / 100);
    counts[code] = (counts[code] ?? 0) + 1;
  }
  assertEqual(counts, { Limited: 1, UR: 3, SR: 12, R: 29, N: 55 });
  assertEqual([0, .01, .04, .16, .45, .999].map((value) => pull(pool, value).code), ["Limited", "UR", "SR", "R", "N", "N"]);
});

test("after deduplication only present tiers contribute, with uniform selection inside each", () => {
  const pool = ready({ id: "1", rarity: "N" }, { id: 1, rarity: "UR" },
    { id: "2", rarity: "SR" }, { id: "3", rarity: "SSR" });
  assertEqual(pool.size, 3);
  assertEqual(pool.tiers.map(({ code, probability }) => [code, probability]), [["UR", .2], ["SR", .8]]);
  assertEqual(pull(pool, .199, .9).item.id, 1);
  assertEqual(pull(pool, .2, .49999).item.id, "2");
  assertEqual(pull(pool, .2, .5).item.id, "3");
});

test("ten independent pulls can all repeat without a guarantee, and NEW counts only once", () => {
  const session = drawSession();
  const pool = ready(...cards);
  const ten = drawCards(pool, session, 10, () => .99);
  assertTrue(ten.every(({ code }) => code === "N"));
  assertEqual(ten.map((card) => card.isNew), [true, ...Array(9).fill(false)]);
  assertEqual(drawCards(pool, session, 10, () => .99), ten.map((card) => ({ ...card, isNew: false })));
  assertEqual(drawCards(pool, session, 1, () => 0)[0].code, "Limited");
  assertEqual(session, { total: 21, seen: new Set(["4", "0"]) });
  assertTrue(drawCards(pool, drawSession(), 1, () => .99)[0].isNew);
});

test("repeats get unique viewer positions without touching gallery ids or images", () => {
  const item = { id: "card", uri: "front", backUri: "back" };
  const ten = drawCards(ready(item), drawSession(), 10);
  const preview = previewSlots(ten, 10);
  assertTrue(preview[0].id !== previewSlots(ten, 20)[0].id);
  assertEqual(new Set(preview.map(({ id }) => id)).size, 10);
  assertTrue(preview.every(({ uri, backUri }) => uri === "front" && backUri === "back"));
  assertTrue(ten.every((entry) => entry.item.id === "card"));
});

test("retrying a failed page completes the unfiltered, deduplicated pool at the same cursor", async () => {
  const collection = { id: Symbol("draw-paging") };
  const detail = detailState(collection.id);
  const previous = api.detailPage;
  const cursors = [];
  const next = () => new Promise((done) => {
    const cancel = subscribe(() => {
      if (detail.loading) return;
      cancel();
      done();
    });
    requestNextPage(collection);
    requestNextPage(collection); // The detail view and simulator can request the same page.
  });
  api.detailPage = async (_, cursor) => {
    cursors.push(cursor);
    if (!cursor) return { detail: { items: cards.slice(0, 3) }, nextCursor: "page2" };
    if (cursors.length === 2) throw new Error("timeout");
    return { detail: { items: cards.slice(2) }, nextCursor: null };
  };
  try {
    setFilter(collection.id, { rarity: "SR" });
    await next();
    assertEqual(buildPool(detail), null);
    await next();
    assertTrue(detail.error);
    assertEqual(buildPool(detail), null);
    await next();
    assertEqual(cursors, [null, "page2", "page2"]);
    assertEqual(visibleItems(collection.id), [cards[2]]);
    assertEqual(buildPool(detail).size, 5);
    assertEqual(buildPool(detail).totalWeight, 100);
  } finally {
    api.detailPage = previous;
  }
});
