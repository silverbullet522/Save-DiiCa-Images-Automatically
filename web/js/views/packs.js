// 卡包: one artist's packs, read on first open, newest first; "N 个卡包" once loaded.
import { formatPublicDate } from "../catalog.js";
import { bookKey } from "../draw-book.js";
import { buildPool, ownedCount } from "../draw.js";
import { galleryMotion } from "../motion.js";
import {
  artwork, checkCircle, favoriteButton, fill, h, icon, notice, selectionBar, setArtwork, setChecked, spinner, syncList,
  drawButton, updateFavorite,
} from "../dom.js";
import { startDownload, status } from "../download.js";
import {
  artist as findArtist, book, cachedDetail, clearSelectedPacks, drawArtists, drawPacks, loadBook, packList,
  requestPacks, selectedPacks, state, toggleFavorite, togglePack,
} from "../state.js";

export function packsView({ artistKey, openPack, drawMode }) {
  const current = () => findArtist(artistKey) ?? (drawMode ? drawArtists().find((row) => row.key === artistKey) : null);
  const avatar = artwork("avatar large", "artists", false);
  const backdrop = h("div", { class: "artist-backdrop", "aria-hidden": "true" }, h("img", { alt: "", decoding: "async" }));
  const sleeve = h("div", { class: "sleeve", "aria-hidden": "true", hidden: true },
    h("span", { class: "record" }), h("img", { alt: "", decoding: "async" }), icon("star"), icon("star"));
  const front = sleeve.querySelector("img");
  front.addEventListener("load", () => { sleeve.hidden = false; });
  front.addEventListener("error", () => { sleeve.hidden = true; });
  const favorite = favoriteButton(() => toggleFavorite(artistKey), true);
  const name = h("h1", { class: "section-title" });
  const subtitle = h("p", { class: "section-subtitle" });
  const header = h("header", { class: "artist-head" }, backdrop, avatar,
    h("div", { class: "artist-bio" }, name, subtitle), favorite, sleeve);
  const notices = h("div", { class: "notices" });
  const grid = h("div", { class: "pack-grid" });
  const loading = h("div", { class: "center-row" }, spinner());
  const el = h("section", { class: drawMode ? "view draw-packs" : "view" }, header, notices, grid, loading);
  const destroy = galleryMotion(el, grid);

  const bar = selectionBar({
    clear: () => clearSelectedPacks(artistKey),
    downloadSelected() {
      const chosen = (packList(artistKey).packs ?? []).filter((pack) => selectedPacks(artistKey).has(pack.id));
      if (chosen.length) startDownload({ packs: chosen });
    },
    downloadAll() {
      const packs = packList(artistKey).packs ?? [];
      if (packs.length) startDownload({ packs });
    },
  });

  function card(pack) {
    if (drawMode) {
      return h("article", { class: "pack-card" },
        h("button", { type: "button", class: "tile-content", onclick: () => openPack(pack),
          "aria-label": `星光抽卡 · ${pack.title}` }, artwork("cover"),
          h("span", { class: "pack-body" }, h("span", { class: "pack-title" }))),
        h("div", { class: "draw-progress" }, icon("star"), h("span", { class: "pack-count" }),
          h("span", { class: "pack-meter" }, h("span"))),
        h("div", { class: "pack-actions" },
          h("button", { type: "button", class: "draw-album", "aria-label": `抽卡图鉴 · ${pack.title}`,
            onclick: () => openPack(pack, "album") }, icon("album"), "抽卡图鉴"),
          drawButton(() => openPack(pack), pack.title)));
    }
    const check = checkCircle(() => togglePack(artistKey, pack.id), `选择卡包 ${pack.title}`);
    return h("article", { class: "pack-card" },
      h("button", { type: "button", class: "tile-content", onclick: () => openPack(pack) },
        artwork("cover"),
        h("span", { class: "pack-body" },
          h("span", { class: "pack-title" }),
          h("span", { class: "pack-meta" },
            h("span", { class: "pack-fact" }, icon("calendar"), h("span", { class: "pack-date" })),
            h("span", { class: "pack-fact" }, icon("cards"), h("span", { class: "pack-count" }))))),
      check);
  }

  function updateCard(element, pack) {
    setArtwork(element, pack.previewUri);
    element.querySelector(".pack-title").textContent = pack.title;
    if (drawMode) {
      const progress = book.entries.get(bookKey(artistKey, pack.id));
      const detail = cachedDetail(pack.id, artistKey);
      const pool = detail?.complete ? buildPool(detail) : null;
      const size = pool?.size ?? progress?.size ?? pack.itemCount ?? 0;
      const owned = pool ? ownedCount(pool, progress) : progress?.owned ?? 0;
      const complete = size > 0 && owned === size;
      const text = complete ? "已集齐" : "已收集";
      element.classList.toggle("complete", complete);
      element.querySelector(".pack-count").textContent = !book.ready
        ? book.error ? "记录不可用" : "读取进度…" : `${text} ${owned} / ${size}`;
      element.querySelector(".pack-meter span").style.width = `${size ? Math.min(100, owned / size * 100) : 0}%`;
      return;
    }
    element.querySelector(".pack-date").textContent = formatPublicDate(pack.publishedAtMs);
    element.querySelector(".pack-count").textContent = `${pack.itemCount} 张`;
    const selected = selectedPacks(artistKey).has(pack.id);
    element.classList.toggle("selected", selected);
    setChecked(element.querySelector(".check"), selected);
  }

  function update() {
    const artist = current();
    let list = packList(artistKey);
    // Read on first open (or after a refresh dropped the list); errors wait for 重试.
    if (findArtist(artistKey) && !list.packs && !list.loading && !list.error) {
      requestPacks(artistKey);
      list = packList(artistKey);
    }
    const packs = drawMode ? drawPacks(artistKey, list.packs ?? []) : list.packs ?? [];
    header.hidden = !artist;
    if (artist) updateFavorite(favorite, artist.name, state.preferences.isFavorite(artistKey));
    const cover = packs.find((pack) => pack.previewUri)?.previewUri;
    setArtwork(backdrop, cover ?? artist?.avatarUri);
    if (cover !== front.getAttribute("src")) sleeve.hidden = true;
    setArtwork(sleeve, cover);
    setArtwork(avatar, artist?.avatarUri);
    name.textContent = artist?.name ?? "";
    const cards = packs.reduce((total, pack) => total + pack.itemCount, 0);
    subtitle.textContent = list.packs || packs.length
      ? `${drawMode ? "星光抽卡 · " : ""}${packs.length} 个卡包 · ${cards} 张卡片` : list.loading ? "正在读取卡包…" : "";
    fill(notices,
      drawMode && book.error ? notice(book.error, loadBook) : null,
      !artist && !state.catalogLoading && !book.loading ? notice("找不到这位艺人。", null, false) : null,
      drawMode && artist && !findArtist(artistKey) ? notice("正在显示本机保存的卡包。", null, false) : null,
      list.error ? notice(`卡包列表读取失败：${list.error}`, () => requestPacks(artistKey)) : null,
      list.packs && !packs.length ? notice("这位艺人暂无公开卡包。", null, false) : null);
    loading.hidden = !(list.loading || (!artist && state.catalogLoading));
    syncList(grid, packs, (pack) => pack.id, card, updateCard);
    if (drawMode) return;

    const chosen = packs.filter((pack) => selectedPacks(artistKey).has(pack.id)).length;
    bar.update(list.packs ? `已选 ${chosen} / ${packs.length} 个卡包` : `已选 ${chosen} 个卡包`,
      chosen, packs.length, status.running);
  }

  return { el, update, destroy, title: () => current()?.name ?? "", bar: drawMode ? null : bar.el };
}
