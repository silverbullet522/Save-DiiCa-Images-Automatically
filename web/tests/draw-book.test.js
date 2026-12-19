import { albumEntries, buildPool, ownedCount, prepareRound } from "../js/draw.js";
import { bookKey, storageMessage } from "../js/draw-book.js";
import { cueSheet, drawSound, renderCue } from "../js/sound.js";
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

test("one deal and per-card rarity cues follow staggered turns with a softer ten-pull mix", () => {
  const results = ["N", "R", "SR", "UR", "Limited"].map((code) => ({ code }));
  const cues = cueSheet(results.concat(results), 855, 148);
  assertEqual(cues.slice(0, 6).map(({ name }) => name), ["deal", "n", "r", "sr", "ur", "limited"]);
  assertEqual(cues[0].time, 0);
  assertEqual(cues.length, 11);
  assertEqual(cues.at(-1).time, 855 + 200 + 9 * 148);
  const [single] = cueSheet([results[0]], 825, 148).slice(1);
  assertTrue(cues.slice(1).every((cue) => cue.gain < single.gain));
  assertTrue(cues.every(({ gain }) => gain <= .7));
});

function samplesFor(name) {
  const work = renderCue(name);
  let step;
  do { step = work.next(); } while (!step.done);
  return step.value;
}

test("all seven synthesized cues match the score's duration, headroom and silent endpoints", () => {
  const expected = {
    deal: [.25, .205], n: [.17, .172], r: [.26, .198], sr: [.43, .225],
    ur: [.7, .254], limited: [1.08, .285], complete: [1.5, .34],
  };
  for (const [name, [duration, peak]] of Object.entries(expected)) {
    const samples = samplesFor(name);
    assertEqual(samples.length, Math.round(24000 * duration));
    assertEqual(samples[0], 0);
    assertEqual(samples.at(-1), 0);
    const max = samples.reduce((value, sample) => Math.max(value, Math.abs(sample)), 0);
    assertTrue(Math.abs(max - peak * 10 ** (-1.5 / 20)) < 1e-6);
    assertTrue(samples.every(Number.isFinite));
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
  const scope = { document: new EventTarget(), AudioContext, fetch: globalThis.fetch };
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
    first.stop();
    assertEqual(stopCount, 11);
    second.unlock();
    second.play([{ name: "n" }]);
    assertEqual(voices.length, 12);
    assertEqual(buffers, [[1, 6000, 24000], [1, 4080, 24000]]);
    assertEqual(requests, []);
  } finally {
    first.destroy();
    second.destroy();
    globalThis.fetch = original;
  }
});
