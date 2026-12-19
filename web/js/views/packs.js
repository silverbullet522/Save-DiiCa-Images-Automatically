// 卡包: one artist's packs, read on first open, newest first; "N 个卡包" once loaded.
import { formatPublicDate } from "../catalog.js";
import { galleryMotion } from "../motion.js";
import {
  artwork, checkCircle, favoriteButton, fill, h, icon, notice, selectionBar, setArtwork, setChecked, spinner, syncList,
  drawButton, updateFavorite,
} from "../dom.js";
import { startDownload, status } from "../download.js";
import {
  artist as findArtist, clearSelectedPacks, packList, requestPacks, selectedPacks, state, toggleFavorite, togglePack,
} from "../state.js";

export function packsView({ artistKey, openPack, openDraw }) {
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
  const el = h("section", { class: "view" }, header, notices, grid, loading);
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
    const check = checkCircle(() => togglePack(artistKey, pack.id), `选择卡包 ${pack.title}`);
    return h("article", { class: "pack-card" },
      h("button", { type: "button", class: "tile-content", onclick: () => openPack(pack) },
        artwork("cover"),
        h("span", { class: "pack-body" },
          h("span", { class: "pack-title" }),
          h("span", { class: "pack-meta" },
            h("span", { class: "pack-fact" }, icon("calendar"), h("span", { class: "pack-date" })),
            h("span", { class: "pack-fact" }, icon("cards"), h("span", { class: "pack-count" }))))),
      drawButton(() => openDraw(pack.id), pack.title), check);
  }

  function updateCard(element, pack) {
    setArtwork(element, pack.previewUri);
    element.querySelector(".pack-title").textContent = pack.title;
    element.querySelector(".pack-date").textContent = formatPublicDate(pack.publishedAtMs);
    element.querySelector(".pack-count").textContent = `${pack.itemCount} 张`;
    const selected = selectedPacks(artistKey).has(pack.id);
    element.classList.toggle("selected", selected);
    setChecked(element.querySelector(".check"), selected);
  }

  function update() {
    const artist = findArtist(artistKey);
    let list = packList(artistKey);
    // Read on first open (or after a refresh dropped the list); errors wait for 重试.
    if (artist && !list.packs && !list.loading && !list.error) {
      requestPacks(artistKey);
      list = packList(artistKey);
    }
    const packs = list.packs ?? [];
    header.hidden = !artist;
    if (artist) updateFavorite(favorite, artist.name, state.preferences.isFavorite(artistKey));
    const cover = packs.find((pack) => pack.previewUri)?.previewUri;
    setArtwork(backdrop, cover ?? artist?.avatarUri);
    if (cover !== front.getAttribute("src")) sleeve.hidden = true;
    setArtwork(sleeve, cover);
    setArtwork(avatar, artist?.avatarUri);
    name.textContent = artist?.name ?? "";
    const cards = packs.reduce((total, pack) => total + pack.itemCount, 0);
    subtitle.textContent = list.packs ? `${packs.length} 个卡包 · ${cards} 张卡片` : list.loading ? "正在读取卡包…" : "";
    fill(notices,
      !artist && !state.catalogLoading ? notice("找不到这位艺人。", null, false) : null,
      list.error ? notice(`卡包列表读取失败：${list.error}`, () => requestPacks(artistKey)) : null,
      list.packs && !packs.length ? notice("这位艺人暂无公开卡包。", null, false) : null);
    loading.hidden = !(list.loading || (!artist && state.catalogLoading));
    syncList(grid, packs, (pack) => pack.id, card, updateCard);

    const chosen = packs.filter((pack) => selectedPacks(artistKey).has(pack.id)).length;
    bar.update(list.packs ? `已选 ${chosen} / ${packs.length} 个卡包` : `已选 ${chosen} 个卡包`,
      chosen, packs.length, status.running);
  }

  return { el, update, destroy, title: () => findArtist(artistKey)?.name ?? "", bar: bar.el };
}
