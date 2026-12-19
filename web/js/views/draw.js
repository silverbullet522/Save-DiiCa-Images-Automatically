import { artwork, fill, h, icon, iconButton, setArtwork, spinner } from "../dom.js";
import { buildPool, ownedCount, previewSlots } from "../draw.js";
import { bookKey, readPool, saveRound, storageMessage } from "../draw-book.js";
import { cueSheet, drawSound } from "../sound.js";
import {
  artist, book, detailState, loadBook, pack, packList, preferenceChanged, refreshCatalog, rememberRound,
  requestNextPage, requestPacks, state,
} from "../state.js";
import { bookPanel } from "./album.js";

const firstTurn = (single) => single ? 825 : 855;
const stagger = 148;
const back = (code = "sealed") => h("img", { src: `icons/draw/${code.toLowerCase()}.webp`, alt: "", draggable: "false" });
const star = () => icon("star");
const label = (tier, code) => h("span", { class: "draw-code", dataset: { tier } }, star(), code);
const text = (className, value) => h("span", { class: className, text: value });

function overview(pool, title, uri) {
  const cover = artwork("draw-cover", "cards", false);
  setArtwork(cover, uri);
  return h("div", { class: "draw-overview" },
    h("div", { class: "draw-display" },
      h("div", { class: "draw-showcase", "aria-hidden": "true" }, back(), back(), back(), cover, star(), star(), star()),
      h("h2", { class: "draw-pack-title", text: title, title })),
    h("section", { class: "draw-info" },
      h("h3", {}, "卡池概率", text("draw-size", `共 ${pool.size} 张`)),
      h("ul", { class: "draw-rates" }, pool.tiers.map(({ tier, code, cards, probability }) =>
        h("li", { dataset: { tier } }, label(tier, code), text("draw-amount", `${cards.length} 张`),
          h("span", { class: "draw-track", "aria-hidden": "true" },
            h("span", { style: { width: `${probability * 100}%` } })),
          h("b", { text: `${Number((probability * 100).toFixed(2))}%` })))),
      h("p", { text: "按本包已有等级分配概率，同级等概率。每抽独立，可重复，无保底。" })));
}

function sparks(tier) {
  const count = { limited: 24, ultra: 18, super: 12, rare: 6, normal: 4 }[tier];
  const burst = h("span", { class: "draw-sparks", "aria-hidden": "true" });
  for (let i = 0; i < count; i++) {
    const dot = star();
    dot.style.setProperty("--angle", `${360 * i / count}deg`);
    dot.style.setProperty("--distance", `${(i % 3) * 12 + 56}%`);
    burst.append(dot);
  }
  return burst;
}

function resultCard(pull, slot, index, single, animate, openResult) {
  const { item, tier, code, isNew } = pull;
  const title = item.title || `卡片 ${index + 1}`;
  const large = single || (window.devicePixelRatio > 1 && window.innerWidth >= 430);
  const uri = (large ? item.mediumUri : item.smallUri) ?? item.mediumUri ?? item.smallUri ?? item.uri;
  const art = h("span", { class: "draw-photo" }, text("draw-fallback", title));
  if (uri) art.append(h("img", { alt: "", src: uri, decoding: "async", onerror: (e) => e.target.remove() }));
  const button = h("button", {
    type: "button", class: "draw-result", dataset: { tier, key: slot }, disabled: true,
    "aria-label": `查看大图，${code} · ${title}${isNew ? "，首次抽到" : ""}`, title,
    onclick: () => openResult(slot),
  }, h("span", { class: "draw-flip", "aria-hidden": "true" },
    animate ? h("span", { class: "draw-back" }, back(), back(code)) : null,
    h("span", { class: "draw-front" }, art, label(tier, code), isNew ? text("draw-new", "NEW") : null)),
  animate ? sparks(tier) : null);
  button.style.setProperty("--deal", `${index * 42}ms`);
  button.style.setProperty("--turn", `${firstTurn(single) + index * stagger}ms`);
  return button;
}

/** Fire once for the highest rarity in a hand, timed to the first matching turn. */
function spotlight(pool, results, cards) {
  const peak = pool.tiers.find((group) => results.some((result) => result.tier === group.tier));
  const peakCard = cards.find((card) => card.dataset.tier === peak.tier);
  const beam = h("div", { class: "draw-beam", dataset: { tier: peak.tier }, "aria-hidden": "true" });
  beam.style.setProperty("--turn", peakCard.style.getPropertyValue("--turn"));
  if (peak.tier === "limited" || peak.tier === "ultra") {
    // Visual decoration never consumes values from the draw's random sequence.
    for (let index = 0; index < 28; index++) {
      const spark = star();
      spark.style.left = `${(index * 37) % 98}%`;
      spark.style.top = `${18 + (index * 13) % 68}%`;
      spark.style.setProperty("--delay", `${index * 12}ms`);
      beam.append(spark);
    }
  }
  return beam;
}

/** The stage stays mounted under the album so Back returns to the same hand. */
export function drawView({ artistKey, packId, close, openResult, openSection }) {
  const key = bookKey(artistKey, packId);
  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  const sound = drawSound(() => state.preferences.sound);
  let pool, collection, progress, timer, panel, section;
  let slots = [], results = [];
  let savedPool = false, reading = false, offline = false, destroyed = false, completed = false;
  const poolButton = h("button", { type: "button", class: "draw-pool", hidden: true, onclick: showPool }, icon("left"), "卡池");
  const soundButton = iconButton("sound", "抽卡音效", toggleSound, { class: "draw-sound" });
  const album = h("button", { type: "button", class: "draw-album", disabled: true, onclick: () => openSection("album") },
    icon("album"), "抽卡图鉴");
  const history = h("button", { type: "button", class: "draw-history", disabled: true, onclick: () => openSection("history") },
    icon("history"), "抽卡记录");
  const toolbar = h("header", { class: "draw-toolbar" },
    h("h1", {}, star(), "星光抽卡"), poolButton, h("div", { class: "draw-links" }, album, history), soundButton,
    iconButton("close", "关闭星光抽卡", close, { class: "draw-close" }));
  const content = h("div", { class: "draw-scroll" });
  const stats = h("div", { class: "draw-stats", title: "进度与记录仅存本机，按卡包单独统计" });
  const problem = h("p", { class: "draw-problem", hidden: true, role: "alert" });
  const one = h("button", { class: "draw-one", type: "button", onclick: () => start(1) });
  const ten = h("button", { class: "draw-ten", type: "button", onclick: () => start(10) });
  const skip = h("button", { class: "draw-skip", type: "button", onclick: () => finish(true) }, "跳过动画", icon("right"));
  const bottom = h("footer", { class: "draw-bottom", hidden: true }, problem, stats,
    h("div", { class: "draw-actions" }, one, ten, skip),
    h("p", { text: "仅本地模拟，非官方概率，不获得实体或账号卡片。" }));
  const screen = h("div", { class: "draw-screen", dataset: { phase: "loading" } }, content, bottom);
  const el = h("section", { class: "draw-dialog", role: "dialog", "aria-modal": "true", "aria-label": "星光抽卡" },
    toolbar, screen);

  function showSound() {
    const enabled = state.preferences.sound;
    fill(soundButton, icon(enabled ? "sound" : "mute"));
    soundButton.setAttribute("aria-pressed", String(enabled));
    soundButton.title = enabled ? "关闭音效" : "开启音效";
  }
  showSound();

  function toggleSound() {
    const saved = state.preferences.setSound(!state.preferences.sound);
    preferenceChanged(saved);
    if (!saved) warn("浏览器无法记住音效偏好，本次设置依然有效。");
    showSound();
    if (state.preferences.sound) {
      sound.unlock();
      sound.play([{ name: "n" }]);
    } else sound.stop();
  }

  function warn(message) {
    problem.textContent = message;
    problem.hidden = !message;
  }

  function controls(phase) {
    screen.dataset.phase = phase;
    const animating = phase === "revealing";
    const again = phase === "result";
    poolButton.hidden = !again;
    bottom.hidden = false;
    skip.hidden = !animating;
    one.hidden = ten.hidden = animating;
    album.disabled = history.disabled = animating;
    if (animating) return;
    fill(one, icon("cards"), again ? "再抽一次" : "单抽");
    fill(ten, star(), again ? "再抽十次" : "十连", star());
    fill(stats, h("span", {}, "累计 ", h("b", { text: progress?.total ?? 0 }), " 抽"),
      star(), h("span", {}, "已收集 ", h("b", { text: `${ownedCount(pool, progress)} / ${pool.size}` }), " 张"));
  }

  function showPool() {
    const returning = screen.dataset.phase === "result";
    slots = results = [];
    sound.stop();
    fill(content, overview(pool, collection.title, collection.previewUri));
    content.scrollTop = 0;
    controls("pool");
    if (returning) one.focus({ preventScroll: true });
  }

  function showSection() {
    const target = section;
    panel?.destroy();
    panel?.el.remove();
    panel = null;
    screen.hidden = toolbar.hidden = !!target;
    if (!target) return;
    sound.stop();
    panel = bookPanel({ section, pool, progress, key, title: collection.title, back: close, openResult, offline });
    el.append(panel.el);
    panel.close.focus({ preventScroll: true });
  }

  function setSection(next) {
    if (next === section) return;
    const trigger = section === "album" ? album : history;
    section = next;
    if (pool) {
      showSection();
      if (!next) trigger.focus({ preventScroll: true });
    }
  }

  async function start(count) {
    const phase = screen.dataset.phase;
    if (section || !pool?.size || !["pool", "result"].includes(phase)) return;
    sound.stop();
    sound.unlock();
    screen.dataset.phase = "saving";
    one.disabled = ten.disabled = poolButton.disabled = album.disabled = history.disabled = true;
    content.inert = true;
    try {
      const owner = artist(artistKey) ?? progress?.artist;
      const batch = await saveRound(key, pool, count, owner, collection, !savedPool);
      rememberRound(batch.progress);
      if (destroyed) return;
      savedPool = true;
      progress = batch.progress;
      results = batch.results;
    } catch (error) {
      if (destroyed) return;
      controls(phase);
      warn(`本次未计入。${storageMessage(error)}`);
      return;
    } finally {
      one.disabled = ten.disabled = poolButton.disabled = false;
      content.inert = false;
    }
    warn(offline ? "离线卡池 · 图片可能暂时不可用" : "");
    slots = previewSlots(results, progress.total);
    completed = progress.owned === pool.size && results.some((result) => result.isNew);
    const animate = !reduced.matches;
    const cards = results.map((pull, index) => resultCard(pull, slots[index].id, index, count === 1, animate, openResult));
    const beam = animate ? spotlight(pool, results, cards) : null;
    const heading = h("h2", { class: "draw-announcement", role: "status" }, "星光汇聚中…");
    const grid = h("div", { class: count === 1 ? "draw-grid single" : "draw-grid", "aria-hidden": "true" }, cards);
    fill(content, h("div", { class: "draw-round" }, beam, heading, grid, text("draw-hint", "轻点卡片查看大图")));
    content.scrollTop = 0;
    controls("revealing");
    if (!animate) finish(true);
    else {
      sound.play(cueSheet(results, firstTurn(count === 1), stagger));
      skip.focus({ preventScroll: true });
      timer = setTimeout(finish, 1850 + (count - 1) * stagger);
    }
  }

  function finish(instant = false) {
    if (screen.dataset.phase !== "revealing") return;
    clearTimeout(timer);
    if (instant) sound.stop();
    if (completed) sound.play([{ name: "complete" }]);
    else if (instant) {
      const best = pool.tiers.find(({ tier }) => results.some((pull) => pull.tier === tier));
      sound.play([{ name: best.code.toLowerCase() }]);
    }
    const gained = results.filter((entry) => entry.isNew).length;
    const headline = completed ? "恭喜集齐全套" : gained ? `新收录 ${gained} 张` : "抽卡结果";
    const grid = content.querySelector(".draw-grid");
    content.querySelectorAll(".draw-beam, .draw-sparks, .draw-back").forEach((node) => node.remove());
    grid.removeAttribute("aria-hidden");
    for (const card of grid.children) card.disabled = false;
    fill(content.querySelector(".draw-announcement"), star(), headline, star());
    controls("result");
    if (!el.inert && !toolbar.contains(document.activeElement)) grid.firstElementChild.focus({ preventScroll: true });
  }

  function waiting(message, retry = null, error = false) {
    const phase = error ? "error" : "loading";
    if (screen.dataset.phase === phase && content.querySelector("p")?.textContent === message) return;
    screen.dataset.phase = phase;
    fill(content, h("div", { class: "draw-waiting", role: error ? "alert" : "status" },
      error ? icon("cards") : spinner(), h("p", { text: message }),
      retry ? h("button", { class: "draw-retry", type: "button", onclick: retry }, icon("refresh"), "重试") : null));
  }

  function ready(data, source) {
    collection = source;
    pool = data;
    showPool();
    if (section) showSection();
  }

  async function restorePool() {
    reading = true;
    waiting("正在读取本机卡池…");
    try {
      const items = await readPool(key);
      if (destroyed) return;
      const cached = items && buildPool({ items, complete: true });
      if (!cached?.size) throw new Error("无本机卡池");
      savedPool = offline = true;
      warn("离线卡池 · 图片可能暂时不可用");
      ready(cached, progress.pack);
    } catch (error) {
      if (!destroyed) waiting(storageMessage(error), restorePool, true);
    }
  }

  function update() {
    if (reading) return;
    if (pool) {
      const latest = book.entries.get(key);
      if (!panel && latest?.total > (progress?.total ?? 0) && ["pool", "result"].includes(screen.dataset.phase)) {
        progress = latest;
        controls(screen.dataset.phase);
      }
      return;
    }
    if (!book.ready) return book.error ? waiting(book.error, loadBook, true) : waiting("正在读取本机记录…");
    progress = book.entries.get(key);
    const source = pack(artistKey, packId);
    const detail = detailState(packId, artistKey);
    if (progress && (!navigator.onLine || detail.error || (!source && (packList(artistKey).error ||
      packList(artistKey).packs || (!artist(artistKey) && !state.catalogLoading))))) return restorePool();
    if (!source) {
      const list = packList(artistKey);
      if (list.error) return waiting(`读取卡包失败：${list.error}`, () => requestPacks(artistKey), true);
      if (list.packs || (!artist(artistKey) && !state.catalogLoading)) {
        return waiting("找不到这个卡包。", refreshCatalog, true);
      }
      if (!list.loading && artist(artistKey)) requestPacks(artistKey);
      return waiting("正在读取卡包…");
    }
    if (detail.error) return waiting(`卡池读取失败：${detail.error}`, () => requestNextPage(source), true);
    const complete = buildPool(detail);
    if (!complete) {
      if (!detail.loading) requestNextPage(source);
      return waiting(`正在读取完整卡池… 已加载 ${detail.items.length} 张`);
    }
    if (!complete.size) return progress ? restorePool() : waiting("这个卡包还没有公开卡片。", null, true);
    ready(complete, { ...source, title: detail.header?.collection?.title ?? source.title,
      itemCount: complete.size, previewUri: source.previewUri ?? detail.header?.coverUri });
  }

  function onKey(event) {
    if (el.inert || event.key !== "Escape" || event.repeat) return;
    event.preventDefault();
    close();
  }
  const onMotion = () => { if (reduced.matches) finish(true); };
  reduced.addEventListener("change", onMotion);
  window.addEventListener("keydown", onKey);

  function destroy() {
    destroyed = true;
    clearTimeout(timer);
    panel?.destroy();
    sound.destroy();
    reduced.removeEventListener("change", onMotion);
    window.removeEventListener("keydown", onKey);
  }
  return { el, update, setSection, destroy, get slots() { return panel?.slots ?? slots; } };
}
