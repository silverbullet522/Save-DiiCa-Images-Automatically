// 卡包: one artist's packs, read on first open, newest first; "N 个卡包" once loaded.
import { formatPublicDate } from "../catalog.js";
import { checkCircle, fill, h, notice, setChecked, spinner, syncList } from "../dom.js";
import { startDownload, status } from "../download.js";
import { artist as findArtist, packList, requestPacks, selectedPacks, state, togglePack } from "../state.js";

export function packsView({ artistKey, openPack }) {
  const avatar = h("img", { alt: "", decoding: "async" });
  const name = h("h1", { class: "section-title" });
  const subtitle = h("p", { class: "section-subtitle" });
  const notices = h("div", { class: "notices" });
  const grid = h("div", { class: "pack-grid" });
  const loading = h("div", { class: "center-row" }, spinner());
  const el = h("section", { class: "view" },
    h("div", { class: "artist-head" }, h("span", { class: "avatar large" }, avatar), h("div", {}, name, subtitle)),
    notices, grid, loading);

  const selectionText = h("span", { class: "selection-text" });
  const downloadSelected = h("button", { class: "button outline", type: "button", text: "下载已选" });
  const downloadAll = h("button", { class: "button", type: "button", text: "全部下载" });
  const bar = h("div", { class: "selection-bar" }, selectionText, h("div", { class: "actions" }, downloadSelected, downloadAll));
  downloadSelected.onclick = () => {
    const chosen = (packList(artistKey).packs ?? []).filter((pack) => selectedPacks(artistKey).has(pack.id));
    if (chosen.length) startDownload({ packs: chosen });
  };
  downloadAll.onclick = () => {
    const packs = packList(artistKey).packs ?? [];
    if (packs.length) startDownload({ packs });
  };

  function card(pack) {
    const cover = h("img", { alt: "", loading: "lazy", decoding: "async" });
    const check = checkCircle(() => togglePack(artistKey, pack.id), "选择卡包");
    return h("a", { class: "pack-card", href: "#", onclick: (event) => { event.preventDefault(); openPack(pack); } },
      h("span", { class: "cover" }, cover),
      h("span", { class: "pack-body" },
        h("span", { class: "pack-title" }),
        h("span", { class: "pack-meta" }, h("span", { class: "pack-facts" }), check)));
  }

  function updateCard(element, pack) {
    const cover = element.querySelector("img");
    if (pack.previewUri && cover.getAttribute("src") !== pack.previewUri) cover.src = pack.previewUri;
    element.querySelector(".pack-title").textContent = pack.title;
    element.querySelector(".pack-facts").textContent = `${formatPublicDate(pack.publishedAtMs)} · ${pack.itemCount} 张`;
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
    if (artist?.avatarUri && avatar.getAttribute("src") !== artist.avatarUri) avatar.src = artist.avatarUri;
    name.textContent = artist?.name ?? "";
    subtitle.textContent = list.packs ? `${packs.length} 个卡包` : list.loading ? "正在读取卡包…" : "";
    fill(notices,
      !artist && !state.catalogLoading ? notice("找不到这位艺人。", null, false) : null,
      list.error ? notice(`卡包列表读取失败：${list.error}`, () => requestPacks(artistKey)) : null,
      list.packs && !packs.length ? notice("这位艺人暂无公开卡包。", null, false) : null);
    loading.hidden = !(list.loading || (!artist && state.catalogLoading));
    syncList(grid, packs, (pack) => pack.id, card, updateCard);

    const chosen = packs.filter((pack) => selectedPacks(artistKey).has(pack.id)).length;
    selectionText.textContent = list.packs ? `已选 ${chosen} / ${packs.length} 个卡包` : `已选 ${chosen} 个卡包`;
    downloadSelected.disabled = chosen === 0 || status.running;
    downloadAll.disabled = packs.length === 0 || status.running;
  }

  return { el, update, title: () => findArtist(artistKey)?.name ?? "", bar };
}
