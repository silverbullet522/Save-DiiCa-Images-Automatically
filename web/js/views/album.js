import { albumEntries } from "../draw.js";
import { readRounds, storageMessage } from "../draw-book.js";
import { fill, h, icon, setChecked } from "../dom.js";

const stamp = new Intl.DateTimeFormat("zh-CN", {
  year: "numeric", month: "2-digit", day: "2-digit", hour: "2-digit", minute: "2-digit", second: "2-digit", hour12: false,
});
const badge = ({ code, tier }) => h("span", { class: "draw-code", text: code, dataset: { tier } });
const backUrl = (code) => `icons/draw/${code.toLowerCase()}.webp`;
const slot = (id) => `album-${id}`;

function collectible(entry, open, index) {
  const { item, copies, tier, code } = entry;
  const owned = copies > 0;
  const title = item.title || "未命名卡片";
  const label = owned ? `已收集 ${copies} 张，查看大图` : "未收集";
  const art = h("span", { class: "album-art" },
    h("span", { class: "album-wait", "aria-hidden": "true" }, icon("star")),
    h("img", { alt: "", loading: index < 10 ? "eager" : "lazy", decoding: "async",
      src: owned ? item.mediumUri ?? item.smallUri ?? item.uri ?? backUrl(code) : backUrl(code),
      onload: (event) => event.target.parentElement.classList.add("ready"),
      onerror(event) {
        const image = event.target;
        image.dataset.fallback = "true";
        if (image.getAttribute("src") !== backUrl(code)) image.src = backUrl(code);
        else image.hidden = true;
      } }),
    badge(entry), h("span", { class: "album-copy" }, icon(owned ? "check" : "lock"), owned ? `×${copies}` : "未收集"));
  return h(owned ? "button" : "article", {
    class: "album-card", title, type: owned ? "button" : null,
    dataset: { key: slot(item.id), tier, owned }, "aria-label": `${title}，${code}，${label}`,
    onclick: owned ? () => open(slot(item.id)) : null,
  }, art, h("span", { class: "album-name", text: title }));
}

function roundRow(round) {
  const count = round.cards.length;
  const start = round.total - count + 1;
  const serial = count === 1 ? `第 ${start} 抽` : `第 ${start}–${round.total} 抽`;
  return h("article", { class: "history-round" },
    h("h3", {}, icon("star"), count === 1 ? "单抽" : "十连", h("span", { text: serial }),
      h("time", { datetime: new Date(round.time).toISOString(), text: stamp.format(round.time) })),
    h("ol", {}, round.cards.map((card, index) =>
      h("li", { class: "history-item" }, h("span", { class: "history-index", text: String(index + 1).padStart(2, "0") }),
        badge(card), h("span", { class: "history-name", text: card.title }),
        card.copies === 1 ? h("b", { class: "history-first", text: "新收录" })
          : h("span", { class: "history-repeat", text: `重复 ×${card.copies}` })))));
}

/** History is paged independently from the network catalog. Keep the current filter under a preview. */
export function bookPanel({ section, pool, progress, key, title, back, openResult, offline }) {
  const album = section === "album";
  const entries = albumEntries(pool, progress);
  const collected = entries.filter(({ copies }) => copies);
  const total = progress?.total ?? 0;
  const close = h("button", { type: "button", class: "panel-back", onclick: back, "aria-label": "返回" }, icon("back"));
  const summary = h("div", { class: "panel-summary" },
    h("h2", { title, text: title }),
    h("div", { class: "panel-count" }, icon("star"), `已收集 ${collected.length} / ${entries.length}`,
      h("span", { class: "panel-meter", "aria-hidden": "true" },
        h("span", { style: { width: `${collected.length / entries.length * 100}%` } })),
      `累计 ${total} 抽`));
  const list = h("div", { class: album ? "album-grid" : "history-list" });
  const tabs = h("div", { class: "album-filters", role: "group", "aria-label": "筛选收集状态" });
  const status = h("p", { class: "panel-message", role: "status", hidden: true });
  const more = h("button", { type: "button", class: "history-more", text: "查看更早记录", hidden: true, onclick: next });
  const scroll = h("div", { class: "panel-scroll" }, list, status, more);
  const el = h("div", { class: "draw-panel", dataset: { section } },
    h("header", { class: "draw-toolbar" }, close, h("h1", {}, album ? "抽卡图鉴" : "抽卡记录"),
      h("span", { class: "panel-source" }, icon(offline ? "cards" : "check"), offline ? "本机卡池" : "仅存本机")),
    summary, album ? tabs : null, scroll);

  let before, destroyed = false;
  async function next() {
    more.disabled = true;
    more.textContent = "正在读取…";
    status.hidden = true;
    try {
      const rounds = await readRounds(key, before);
      if (destroyed) return;
      list.append(...rounds.map(roundRow));
      const last = rounds.at(-1);
      before = last?.total;
      more.hidden = !last || last.total === last.cards.length;
      more.textContent = "查看更早记录";
      if (!list.childElementCount) {
        status.textContent = "还没有抽卡记录。第一张卡片会出现在哪里呢？";
        status.hidden = false;
      }
    } catch (error) {
      status.textContent = storageMessage(error);
      status.hidden = false;
      more.textContent = "重试";
      more.hidden = false;
    } finally {
      more.disabled = false;
    }
  }

  function filter(value) {
    for (const tab of tabs.children) setChecked(tab, tab.dataset.filter === value);
    const shown = entries.filter((entry) => value === "all" || (value === "owned") === (entry.copies > 0));
    fill(list, shown.map((entry, index) => collectible(entry, openResult, index)));
    scroll.scrollTop = 0;
    status.hidden = !!shown.length;
    if (!shown.length) status.textContent = value === "missing" ? "全套已集齐，星光满册！" : "还没有收集到卡片，去试试单抽或十连吧。";
  }

  if (album) {
    for (const [value, name, count] of [["all", "全部", entries.length], ["owned", "已收集", collected.length],
      ["missing", "未收集", entries.length - collected.length]]) {
      tabs.append(h("button", { type: "button", class: "album-filter", dataset: { filter: value },
        onclick: () => filter(value) }, name, h("span", { text: count })));
    }
    filter("all");
  } else next();

  return {
    el, close, destroy: () => { destroyed = true; },
    slots: album ? collected.map(({ item }) => ({ ...item, id: slot(item.id) })) : [],
  };
}
