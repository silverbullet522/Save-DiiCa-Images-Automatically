// 卡包详情: cover, facts, description, filters and the card grid, read 24 cards at a time.
import { KIND_LABELS, formatPublicDate, orderRarities } from "../catalog.js";
import { checkCircle, fill, h, notice, setChecked, spinner, syncList } from "../dom.js";
import { startDownload, status } from "../download.js";
import {
  artist as findArtist, detailState, filterOf, pack as findPack, packList, requestNextPage, requestPacks,
  selectedItems, setFilter, state, toggleItem, visibleItems,
} from "../state.js";

const SMALL_CARD_WIDTH = 159; // smallUri card fronts are 159 px wide

/** The image the grid shows for a card; the preview shows it until the original arrives. */
export const gridImageUri = (item, tileWidthPx) =>
  (tileWidthPx <= SMALL_CARD_WIDTH * 1.25 ? item.smallUri : item.mediumUri) ?? item.smallUri ?? item.uri;

export function detailView({ artistKey, packId, openCard }) {
  const missing = h("div", { class: "center-row" });
  const cover = h("img", { alt: "", decoding: "async" });
  const title = h("h1", { class: "detail-title" });
  const date = h("span", { class: "fact-value" });
  const count = h("span", { class: "fact-value" });
  const description = h("p", { class: "description" });
  const more = h("button", { class: "text-button", type: "button", hidden: true });
  let expanded = false;
  more.onclick = () => {
    expanded = !expanded;
    description.classList.toggle("expanded", expanded);
    more.textContent = expanded ? "收起" : "展开";
  };
  const loaded = h("span", { class: "section-subtitle inline" });
  const filters = h("div", { class: "filters" });
  const grid = h("div", { class: "card-grid" });
  const footer = h("div", { class: "list-footer" });
  const body = h("div", { class: "detail-body" },
    h("div", { class: "detail-head" },
      h("span", { class: "cover detail-cover" }, cover),
      h("div", { class: "detail-info" },
        title,
        h("div", { class: "facts" },
          h("div", { class: "fact" }, h("span", { class: "fact-name", text: "公开日期" }), date),
          h("div", { class: "fact" }, h("span", { class: "fact-name", text: "卡片" }), count)),
        h("hr"),
        h("h2", { class: "minor-title", text: "介绍" }),
        description, more)),
    h("div", { class: "cards-head" }, h("h2", { class: "section-title small", text: "卡片" }), loaded),
    filters, grid, footer);
  const el = h("section", { class: "view detail" }, missing, body);

  const selectionText = h("span", { class: "selection-text" });
  const downloadSelected = h("button", { class: "button outline", type: "button", text: "下载选中" });
  const downloadAll = h("button", { class: "button", type: "button", text: "全部下载" });
  const bar = h("div", { class: "selection-bar" }, selectionText, h("div", { class: "actions" }, downloadSelected, downloadAll));

  const current = () => findPack(artistKey, packId);
  const shown = () => detailState(packId).header?.collection ?? current();
  downloadSelected.onclick = () => {
    const detail = detailState(packId);
    const chosen = detail.items.filter((item) => selectedItems(packId).has(item.id));
    if (chosen.length) startDownload({ pack: shown(), items: chosen, context: [...detail.items] });
  };
  downloadAll.onclick = () => {
    if (shown()) startDownload({ packs: [shown()] });
  };

  let tileWidth = 0;
  const measure = () => {
    const first = Number.parseFloat(getComputedStyle(grid).gridTemplateColumns);
    if (first > 0) tileWidth = first * (window.devicePixelRatio || 1);
  };
  const resize = new ResizeObserver(() => {
    const before = tileWidth;
    measure();
    if (before && tileWidth > before) for (const element of grid.children) upgrade(element);
  });
  resize.observe(grid);
  const items = new Map();

  function upgrade(element) {
    const item = items.get(element.dataset.key);
    const image = element.querySelector("img");
    const uri = item && gridImageUri(item, tileWidth);
    // Only ever move to the larger image, so a narrower window does not reload anything.
    if (uri && image.getAttribute("src") !== uri && !(image.src && uri === item.smallUri)) image.src = uri;
  }

  function tile(item) {
    const image = h("img", { alt: "", loading: "lazy", decoding: "async" });
    const check = checkCircle(() => toggleItem(packId, item.id), "选择卡片");
    return h("a", { class: "card-tile", href: "#", onclick: (event) => { event.preventDefault(); openCard(items.get(event.currentTarget.dataset.key)); } },
      h("span", { class: "card-image" }, image, check),
      h("span", { class: "card-title" }),
      h("span", { class: "card-meta" }, h("span", { class: "rarity" }), h("span", { class: "type-chip" })));
  }

  function updateTile(element, item) {
    items.set(String(item.id), item);
    if (!tileWidth) measure();
    const image = element.querySelector("img");
    if (!image.getAttribute("src")) image.src = gridImageUri(item, tileWidth || 300);
    image.alt = item.title;
    element.querySelector(".card-title").textContent = item.title;
    element.querySelector(".rarity").textContent = item.rarity ?? "";
    const kind = element.querySelector(".type-chip");
    kind.textContent = KIND_LABELS[item.kind] ?? "";
    kind.hidden = !KIND_LABELS[item.kind];
    const selected = selectedItems(packId).has(item.id);
    element.classList.toggle("selected", selected);
    setChecked(element.querySelector(".check"), selected);
  }

  function filterRow(name, options, chosen, label, select) {
    return h("div", { class: "filter-row" }, h("span", { class: "filter-name", text: name }),
      h("div", { class: "chips" }, options.map((option) => h("button", {
        class: `chip${option === chosen ? " selected" : ""}`, type: "button", "aria-pressed": String(option === chosen),
        text: option == null ? "全部" : label(option), onclick: () => select(option),
      }))));
  }

  let filterKey = "";
  function updateFilters(detail, filter) {
    const kinds = Object.keys(KIND_LABELS).filter((kind) => detail.items.some((item) => item.kind === kind));
    const rarities = orderRarities(detail.items.map((item) => item.rarity));
    const key = JSON.stringify([kinds, rarities, filter]);
    if (key === filterKey) return;
    filterKey = key;
    fill(filters,
      kinds.length ? filterRow("类型", [null, ...kinds], filter.kind, (kind) => KIND_LABELS[kind] ?? kind,
        (kind) => setFilter(packId, { ...filter, kind })) : null,
      rarities.length > 1 ? filterRow("稀有度", [null, ...rarities], filter.rarity, (rarity) => rarity,
        (rarity) => setFilter(packId, { ...filter, rarity })) : null);
  }

  const nearEnd = () => footer.getBoundingClientRect().top < window.innerHeight + 800;
  const observer = new IntersectionObserver((entries) => {
    if (entries.some((entry) => entry.isIntersecting)) loadMore();
  }, { rootMargin: "800px 0px" });
  observer.observe(footer);

  function loadMore() {
    const collection = current();
    const detail = detailState(packId);
    if (collection && !detail.loading && !detail.complete && !detail.error) requestNextPage(collection);
  }

  function update() {
    const collection = current();
    const list = packList(artistKey);
    // Opened straight from a link (or after a refresh): read this artist's packs first.
    if (!collection && findArtist(artistKey) && !list.packs && !list.loading && !list.error) requestPacks(artistKey);
    body.hidden = !collection;
    if (!collection) {
      fill(missing,
        state.catalogLoading || list.loading ? spinner()
          : list.error ? notice(`卡包列表读取失败：${list.error}`, () => requestPacks(artistKey))
            : h("p", { class: "muted", text: "找不到这个卡包。" }));
      missing.hidden = false;
      selectionText.textContent = "";
      downloadSelected.disabled = true;
      downloadAll.disabled = true;
      return;
    }
    missing.hidden = true;
    const detail = detailState(packId);
    if (!detail.items.length && !detail.loading && !detail.complete && !detail.error) requestNextPage(collection);
    const pack = shown();
    const coverUri = collection.previewUri ?? detail.header?.coverUri;
    if (coverUri && cover.getAttribute("src") !== coverUri) cover.src = coverUri;
    title.textContent = pack.title;
    date.textContent = formatPublicDate(pack.publishedAtMs);
    count.textContent = `${pack.itemCount} 张`;
    const header = detail.header;
    const text = header == null ? "正在读取卡包…" : header.description.trim() ? header.description : "暂无描述";
    if (description.textContent !== text) {
      description.textContent = text;
      description.classList.toggle("muted", !header?.description.trim());
      requestAnimationFrame(() => {
        more.hidden = !(expanded || description.scrollHeight > description.clientHeight + 1);
        more.textContent = expanded ? "收起" : "展开";
      });
    }

    const filter = filterOf(packId);
    const visible = visibleItems(packId);
    const progress = `已加载 ${detail.items.length} / ${pack.itemCount} 张`;
    loaded.textContent = filter.kind || filter.rarity ? `显示 ${visible.length} 张 · ${progress}` : progress;
    updateFilters(detail, filter);
    syncList(grid, visible, (item) => item.id, tile, updateTile);
    fill(footer,
      detail.error ? notice(`卡片列表加载失败：${detail.error}`, () => requestNextPage(collection))
        : detail.loading ? h("span", { class: "muted small loading-row" }, spinner(true), "继续读取卡片…")
          : !visible.length && detail.complete ? h("span", { class: "muted", text: "没有符合条件的卡片" })
            : detail.complete ? h("span", { class: "muted small", text: "已显示全部公开卡片" }) : null);
    if (!detail.loading && !detail.complete && !detail.error && detail.items.length && nearEnd()) {
      queueMicrotask(loadMore);
    }

    const chosen = detail.items.filter((item) => selectedItems(packId).has(item.id)).length;
    selectionText.textContent = `已选 ${chosen} 张卡片`;
    downloadSelected.disabled = chosen === 0 || status.running;
    downloadAll.disabled = status.running;
  }

  function destroy() {
    observer.disconnect();
    resize.disconnect();
  }

  return { el, update, destroy, title: () => shown()?.title ?? "", bar };
}
