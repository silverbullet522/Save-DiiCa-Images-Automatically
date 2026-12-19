import { albumEntries, buildPool, ownedCount, prepareRound } from "../js/draw.js";
import { bookKey, storageMessage } from "../js/draw-book.js";
import { cueSheet, drawSound, instantCues } from "../js/sound.js";
import { RATE, renderCue } from "../js/sound-design.js";
import { galleryPreferences } from "../js/preferences.js";
import { book, detailState, drawArtists, drawPacks, state } from "../js/state.js";
import { assertEqual, assertTrue, test } from "./harness.js";

const active = (...items) => buildPool({ complete: true, items });
const common = { id: "A", title: "Summer", rarity: "N" };
const limited = { id: "B", title: "Winter", rarity: "L" };
const pool = active(common, limited);

test("pack progress and loaded details are isolated by service and pack ID", () => {
  const key = bookKey("Liyuu:x", "same");
  assertEqual(bookKey("Liyuu:y", "same"), key);
  assertTrue(bookKey("Liella:x", "same") !== key);
  assertTrue(bookKey("Liyuu:x", "other") !== key);
  assertTrue(detailState("same", "Liyuu:x") === detailState("same", "Liyuu"));
  assertTrue(detailState("same", "Liyuu:x") !== detailState("same", "Liella:x"));
});

test("serialized summaries resume totals, number every copy and award NEW exactly once", () => {
  const single = prepareRound(pool, null, 1, () => 0, 1234);
  const ten = prepareRound(pool, structuredClone(single.progress), 10, () => 0, 1234);
  assertEqual(single.round, { time: 1234, total: 1,
    cards: [{ id: "B", title: "Winter", tier: "limited", code: "Limited", copies: 1 }] });
  assertEqual(ten.round.cards.map((item) => item.copies), [2, 3, 4, 5, 6, 7, 8, 9, 10, 11]);
  assertEqual(ten.progress.total, 11);
  assertEqual(ten.progress.owned, 1);
  assertTrue(ten.results.every(({ isNew }) => !isNew));
  assertTrue(single.results[0].isNew);
});

test("a failed save can discard a pending batch without changing stored counts or the next draw", () => {
  const saved = prepareRound(pool, null, 1, () => .9).progress;
  const rejected = prepareRound(pool, saved, 10, () => 0);
  assertEqual(rejected.progress.owned, 2);
  assertEqual(saved.total, 1);
  assertEqual([...saved.copies], [["A", 1]]);
  const retry = prepareRound(pool, saved, 1, () => 0);
  assertEqual(retry.progress.total, 2);
  assertEqual(retry.progress.owned, 2);
  assertTrue(retry.results[0].isNew);
  assertTrue(storageMessage({ name: "QuotaExceededError" }).includes("空间"));
});

test("album keeps gallery order with both owned and missing cards, without exposing retired cards", () => {
  const saved = prepareRound(pool, null, 1, () => 0);
  const album = albumEntries(pool, saved.progress);
  assertEqual(album.map(({ item, code, copies }) => [item.id, code, copies]), [["A", "N", 0], ["B", "Limited", 1]]);
  const revised = active(common, { ...limited, id: "C" });
  assertEqual(ownedCount(revised, saved.progress), 0);
  assertEqual(albumEntries(revised, saved.progress).map(({ copies }) => copies), [0, 0]);
  assertEqual(saved.round.cards[0].id, "B");
  assertEqual(ownedCount(pool, saved.progress), 1);
});

test("ten ordered slots preserve the original card names, rarity and repeats across catalog changes", () => {
  const card = { ...common };
  const sequence = Array.from({ length: 20 }, (_, i) => i % 4 === 0 ? .8 : 0);
  const batch = prepareRound(active(card, limited), null, 10, () => sequence.shift(), 9000);
  card.title = "Changed";
  card.rarity = "UR";
  assertEqual(batch.round.cards.map(({ id }) => id).join(""), "ABABABABAB");
  assertEqual(batch.round.cards.map(({ copies }) => copies), [1,1,2,2,3,3,4,4,5,5]);
  assertEqual(batch.round.cards[0].title, "Summer");
  assertEqual(batch.round.cards[0].code, "N");
  assertEqual(batch.round.time, 9000);
  assertEqual(batch.progress.owned, 2);
});

test("offline draw shelves append only saved packs and prefer current online metadata", () => {
  const artist = { key: "test:offline", name: "Singer" };
  const pack = { id: "1", title: "Saved" };
  const key = bookKey(artist.key, pack.id);
  const current = { ...pack, title: "Updated" };
  book.entries.set(key, { artist, pack });
  try {
    assertTrue(drawArtists().includes(artist));
    assertTrue(!state.artists.includes(artist));
    assertEqual(drawPacks(artist.key, []), [pack]);
    assertEqual(drawPacks(artist.key, [current]), [current]);
    assertEqual(drawPacks("test:other", []), []);
  } finally {
    book.entries.delete(key);
  }
});

test("audio starts enabled and remembers mute independently of other preferences", () => {
  const values = new Map();
  const storage = { getItem: (key) => values.get(key), setItem: (key, value) => values.set(key, value) };
  const first = galleryPreferences(storage);
  assertTrue(first.sound);
  assertTrue(first.setSound(false));
  first.setTheme("dark");
  const restored = galleryPreferences(storage);
  assertEqual(restored.sound, false);
  assertTrue(restored.setSound(true));
  assertEqual(galleryPreferences(storage).sound, true);
  assertEqual(galleryPreferences(storage).theme, "dark");
});

const hand = (...codes) => codes.map((code) => ({ code }));

test("ordinary ten-pulls keep every flip, with less gain than a single card", () => {
  const cards = Array.from({ length: 10 }, (_, index) => ({ code: index % 2 ? "N" : "R" }));
  const cues = cueSheet(cards, 855, 148);
  assertEqual(cues[0].name, "deal");
  assertEqual(cues[0].time, 0);
  assertEqual(cues.length, 11);
  const single = cueSheet(hand("N"), 825, 148)[1];
  for (let i = 0; i < cards.length; i++) {
    const cue = cues[i + 1];
    assertEqual(cue.name, cards[i].code.toLowerCase());
    assertTrue(cue.time - 855 - 148 * i >= 230 && cue.time - 855 - 148 * i <= 285);
    assertTrue(cue.gain < single.gain && cue.gain >= .45);
  }
});

test("top-tier singles charge, leave a short pause and hit as the image turns face up", () => {
  for (const code of ["UR", "Limited"]) {
    const sheet = cueSheet(hand(code), 825, 148);
    assertEqual(sheet.map(({ name }) => name), ["deal", "charge", code.toLowerCase()]);
    const [, charge, hit] = sheet;
    assertEqual(hit.time - charge.time, 410);
    assertTrue(hit.time > 1050 && hit.time < 1110);
    assertTrue(hit.gain > charge.gain && hit.gain >= .8 && hit.gain < 1);
  }
});

test("the first Limited owns the spotlight even when a UR appears earlier in the hand", () => {
  const cards = hand("N", "UR", "SR", "N", "R", "Limited", "Limited", "UR", "SR", "R");
  const sheet = cueSheet(cards, 855, 148);
  assertEqual(sheet.length, 12);
  assertTrue(sheet.every(({ time }, index) => !index || time >= sheet[index - 1].time));
  const charges = sheet.filter(({ name }) => name === "charge");
  const reveals = sheet.filter(({ name }) => !["deal", "charge"].includes(name));
  assertEqual(reveals.map(({ name }) => name),
    ["n", "spark", "spark", "n", "r", "limited", "spark", "spark", "spark", "r"]);
  assertEqual(charges.length, 1);
  assertEqual(reveals[5].time - charges[0].time, 410);
  assertTrue(reveals[5].gain >= .8);
  assertTrue(reveals[0].gain > .4);
  for (const i of [3, 4, 6, 7]) assertTrue(reveals[i].gain <= .22);
});

test("repeated high cards get short sparkles and SR never triggers a UR charge", () => {
  for (const code of ["SR", "UR", "Limited"]) {
    const sheet = cueSheet(Array.from({ length: 10 }, () => ({ code })), 855, 148);
    assertEqual(sheet.filter(({ name }) => name === "charge").length, code === "SR" ? 0 : 1);
    assertEqual(sheet.filter(({ name }) => name === code.toLowerCase()).length, 1);
    assertEqual(sheet.filter(({ name }) => name === "spark").length, 9);
  }
});

test("celebration follows a late impact, while reduced motion needs only one immediate cue", () => {
  const cards = hand("N", "N", "SR", "N", "R", "N", "N", "N", "N", "UR");
  const sheet = cueSheet(cards, 855, 148, 3182);
  const [impact, celebration] = sheet.slice(-2);
  assertEqual(impact.name, "ur");
  assertEqual(celebration.name, "complete");
  assertTrue(celebration.time >= 3182 && celebration.time - impact.time >= 1000);
  assertEqual(instantCues(cards, false).map(({ name, time }) => [name, time]), [["ur", 0]]);
  assertEqual(instantCues(cards, true).map(({ name, time }) => [name, time]), [["complete", 0]]);
});

function samplesFor(name) {
  const work = renderCue(name);
  let step;
  do { step = work.next(); } while (!step.done);
  return step.value;
}

test("nine synthesized cues keep safe headroom, distinct durations and silent endpoints", () => {
  // Allow sound design changes while protecting the short transients and long reveal tails.
  const ranges = {
    deal: [.22, .6, .2, .52], n: [.07, .26, .16, .4], r: [.1, .35, .18, .47],
    sr: [.4, 1, .25, .7], spark: [.12, .48, .17, .52], charge: [.36, .46, .32, .7],
    ur: [1.2, 2.1, .6, .95], limited: [1.55, 2.5, .62, .98], complete: [1.75, 3, .48, .95],
  };
  for (const [name, [shortest, longest, minPeak, maxPeak]] of Object.entries(ranges)) {
    const samples = samplesFor(name);
    const duration = samples.length / RATE;
    assertTrue(duration >= shortest && duration <= longest, name);
    assertTrue(samples.every(Number.isFinite), name);
    assertEqual(samples[0], 0);
    assertEqual(samples.at(-1), 0);
    const max = samples.reduce((value, sample) => Math.max(value, Math.abs(sample)), 0);
    assertTrue(max >= minPeak && max <= maxPeak, name);
    if (name === "charge") assertTrue(samples.slice(-RATE * .02).every((value) => Math.abs(value) < .01));
  }
});

test("paper noise is deterministic and does not consume the draw's random stream", () => {
  const previous = Math.random;
  try {
    Math.random = () => { throw new Error("Unexpected draw randomness"); };
    const first = samplesFor("deal");
    samplesFor("r");
    const replay = samplesFor("deal");
    assertTrue(first.every((sample, index) => sample === replay[index]));
    assertTrue(first.slice(0, 240).some((sample) => Math.abs(sample) > .001));
  } finally {
    Math.random = previous;
  }
});

test("live playback needs no network, builds only used cues and reuses them across packs", async () => {
  const requests = [];
  const voices = [];
  const buffers = [];
  let enabled = false;
  let stopCount = 0;
  const node = () => ({ connect(target) { return target; }, disconnect() {} });
  class AudioContext {
    state = "running";
    currentTime = 3;
    createDynamicsCompressor() { return { ...node(), threshold: {}, knee: {}, ratio: {} }; }
    createGain() { return { ...node(), gain: {} }; }
    createBuffer(channels, length, rate) {
      const data = new Float32Array(length);
      buffers.push([channels, length, rate]);
      return { getChannelData: () => data };
    }
    createBufferSource() {
      return { ...node(), start: (time) => voices.push(time), stop: () => stopCount++ };
    }
  }
  const original = globalThis.fetch;
  globalThis.fetch = async (...args) => { requests.push(args); return null; };
  const scope = Object.assign(new EventTarget(), { document: new EventTarget(), AudioContext, fetch: globalThis.fetch });
  const sheet = cueSheet(Array.from({ length: 10 }, () => ({ code: "N" })), 855, 148);
  const first = drawSound(() => enabled, scope);
  const second = drawSound(() => enabled, scope);
  try {
    first.unlock();
    first.play(sheet);
    assertEqual(voices, []);
    enabled = true;
    first.unlock();
    assertEqual(buffers, []);
    first.play(sheet);
    for (let i = 0; i < 50 && voices.length < 11; i++) await new Promise((resolve) => setTimeout(resolve, 10));
    assertEqual(voices, sheet.map((event) => 3 + event.time / 1000));
    scope.document.hidden = true;
    scope.document.dispatchEvent(new Event("visibilitychange"));
    assertEqual(stopCount, 11);
    first.play(sheet);
    assertEqual(voices.length, 11);
    scope.document.hidden = false;
    scope.document.dispatchEvent(new Event("visibilitychange"));
    assertEqual(voices.length, 11);
    first.play(sheet);
    first.stop();
    assertEqual(stopCount, 22);
    second.unlock();
    second.play([{ name: "n" }]);
    assertEqual(voices.length, 23);
    scope.dispatchEvent(new Event("pagehide"));
    assertEqual(stopCount, 23);
    assertEqual(buffers.length, 2);
    assertTrue(buffers.every(([channels, length, rate]) => channels === 1 && length > 0 && rate === RATE));
    assertEqual(requests, []);
  } finally {
    first.destroy();
    second.destroy();
    globalThis.fetch = original;
  }
});
