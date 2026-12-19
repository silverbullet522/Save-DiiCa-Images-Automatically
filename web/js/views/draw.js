import { artwork, fill, h, icon, iconButton, setArtwork, spinner } from "../dom.js";
import { buildPool, drawCards, drawSession, previewSlots } from "../draw.js";
import { artist, detailState, pack, packList, refreshCatalog, requestNextPage, requestPacks, state } from "../state.js";

const sessions = new Map();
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
  button.style.setProperty("--turn", `${(single ? 825 : 855) + index * stagger}ms`);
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

/** One mounted overlay. Only a finished round can open a viewer, and only one round can be active. */
export function drawView({ artistKey, packId, close, openResult }) {
  const key = JSON.stringify([artistKey, packId]);
  if (!sessions.has(key)) sessions.set(key, drawSession());
  const session = sessions.get(key);
  const reduced = matchMedia("(prefers-reduced-motion: reduce)");
  let pool, title, uri, timer;
  let slots = [], results = [];
  const poolButton = h("button", { type: "button", class: "draw-pool", hidden: true, onclick: showPool }, icon("left"), "卡池");
  const toolbar = h("header", { class: "draw-toolbar" },
    h("h1", {}, star(), "星光抽卡"), poolButton,
    iconButton("close", "关闭模拟抽卡", close, { class: "draw-close" }));
  const content = h("div", { class: "draw-scroll" });
  const stats = h("div", { class: "draw-stats", title: "按卡包单独统计，刷新页面后清空" });
  const one = h("button", { class: "draw-one", type: "button", onclick: () => start(1) });
  const ten = h("button", { class: "draw-ten", type: "button", onclick: () => start(10) });
  const skip = h("button", { class: "draw-skip", type: "button", onclick: finish }, "跳过动画", icon("right"));
  const bottom = h("footer", { class: "draw-bottom" }, stats,
    h("div", { class: "draw-actions" }, one, ten, skip),
    h("p", { text: "仅本地模拟，非官方概率，不获得实体或账号卡片。" }));
  const screen = h("div", { class: "draw-screen", dataset: { phase: "loading" } }, content, bottom);
  const el = h("section", { class: "draw-dialog", role: "dialog", "aria-modal": "true", "aria-label": "星光抽卡" },
    toolbar, screen);
  bottom.hidden = true;

  function controls(phase) {
    screen.dataset.phase = phase;
    const animating = phase === "revealing";
    const again = phase === "result";
    poolButton.hidden = !again;
    bottom.hidden = false;
    skip.hidden = !animating;
    one.hidden = ten.hidden = animating;
    if (animating) return;
    fill(one, icon("cards"), again ? "再抽一次" : "单抽");
    fill(ten, star(), again ? "再抽十次" : "十连", star());
    fill(stats, h("span", {}, "本次累计 ", h("b", { text: session.total }), " 抽"),
      star(), h("span", {}, "集齐 ", h("b", { text: `${session.seen.size} / ${pool.size}` }), " 张"));
  }

  function showPool() {
    const returning = screen.dataset.phase === "result";
    slots = results = [];
    fill(content, overview(pool, title, uri));
    content.scrollTop = 0;
    controls("pool");
    if (returning) one.focus({ preventScroll: true });
  }

  function start(count) {
    if (!pool?.size || !["pool", "result"].includes(screen.dataset.phase)) return;
    results = drawCards(pool, session, count);
    slots = previewSlots(results, session.total);
    const animate = !reduced.matches;
    const cards = results.map((pull, index) => resultCard(pull, slots[index].id, index, count === 1, animate, openResult));
    const beam = animate ? spotlight(pool, results, cards) : null;
    const heading = h("h2", { class: "draw-announcement", role: "status" }, "星光汇聚中…");
    const grid = h("div", { class: count === 1 ? "draw-grid single" : "draw-grid", "aria-hidden": "true" }, cards);
    fill(content, h("div", { class: "draw-round" }, beam, heading, grid,
      text("draw-hint", "轻点卡片查看大图")));
    content.scrollTop = 0;
    controls("revealing");
    if (!animate) finish();
    else {
      skip.focus({ preventScroll: true });
      // Presentation never drives the outcome. Skip and timeout settle this same batch once.
      timer = setTimeout(finish, 1850 + (count - 1) * stagger);
    }
  }

  function finish() {
    if (screen.dataset.phase !== "revealing") return;
    clearTimeout(timer);
    const gained = results.filter((entry) => entry.isNew).length;
    const complete = gained > 0 && session.seen.size === pool.size;
    const headline = complete ? "恭喜集齐全套" : gained ? `新收录 ${gained} 张` : "抽卡结果";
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

  function update() {
    if (pool) return;
    const collection = pack(artistKey, packId);
    if (!collection) {
      const list = packList(artistKey);
      if (list.error) return waiting(`读取卡包失败：${list.error}`, () => requestPacks(artistKey), true);
      if (list.packs || (!artist(artistKey) && !state.catalogLoading)) {
        return waiting("找不到这个卡包。", refreshCatalog, true);
      }
      if (!list.loading && artist(artistKey)) requestPacks(artistKey);
      return waiting("正在读取卡包…");
    }
    const detail = detailState(packId);
    if (detail.error) return waiting(`卡池读取失败：${detail.error}`, () => requestNextPage(collection), true);
    pool = buildPool(detail);
    if (!pool) {
      if (!detail.loading) requestNextPage(collection);
      return waiting(`正在读取完整卡池… 已加载 ${detail.items.length} 张`);
    }
    if (!pool.size) return waiting("这个卡包还没有公开卡片。", null, true);
    title = detail.header?.collection?.title ?? collection.title;
    uri = collection.previewUri ?? detail.header?.coverUri;
    showPool();
  }

  function onKey(event) {
    if (el.inert || event.key !== "Escape" || event.repeat) return;
    event.preventDefault();
    close();
  }
  const onMotion = () => { if (reduced.matches) finish(); };
  reduced.addEventListener("change", onMotion);
  window.addEventListener("keydown", onKey);

  function destroy() {
    clearTimeout(timer);
    reduced.removeEventListener("change", onMotion);
    window.removeEventListener("keydown", onKey);
  }
  return { el, update, destroy, get slots() { return slots; } };
}
