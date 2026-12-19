// The root view stays mounted below packs and details, preserving search and scroll on return.
import { filterArtists } from "../catalog.js";
import { artwork, fill, h, icon, iconButton, notice, setArtwork, setChecked, syncList } from "../dom.js";
import { refreshCatalog, state } from "../state.js";

export function artistsView({ open }) {
  const count = h("span");
  const banner = h("header", { class: "collection-banner" },
    h("div", { class: "stage-art", "aria-hidden": "true" },
      h("img", { src: "icons/collection-stage.webp", alt: "", fetchpriority: "high" })),
    h("div", { class: "star-trail", "aria-hidden": "true" }, icon("star"), icon("star"), icon("star")),
    h("div", { class: "banner-copy" },
      h("p", { class: "eyebrow", lang: "en" }, icon("star"), "DiiCa COLLECTION"),
      h("h1", { text: "艺人图鉴" }),
      h("p", { class: "artist-count" }, icon("artists"), count)));

  const search = h("input", {
    type: "search", placeholder: "搜索艺人", "aria-label": "搜索艺人", "aria-keyshortcuts": "/",
    autocomplete: "off", spellcheck: "false", enterkeyhint: "search", oninput: update,
  });
  const clear = iconButton("close", "清空搜索", clearQuery, { hidden: true });
  const shortcut = h("kbd", { text: "/", "aria-hidden": "true" });
  const matches = h("span", { class: "matches", role: "status" });
  const gridButton = iconButton("grid", "网格视图", () => switchLayout(false));
  const listButton = iconButton("list", "列表视图", () => switchLayout(true));
  const tools = h("div", { class: "gallery-tools" },
    h("form", { class: "artist-search", role: "search", onsubmit: (event) => {
      event.preventDefault();
      search.blur();
    } }, icon("search"), search, matches, clear, shortcut),
    h("div", { class: "layout-picker", role: "group", "aria-label": "艺人显示方式" }, gridButton, listButton));
  const notices = h("div", { class: "notices" });
  const grid = h("div", { class: "artist-grid" });
  const empty = h("div", { class: "search-empty", hidden: true },
    icon("search"), h("p", { text: "没有找到匹配的艺人" }),
    h("button", { class: "text-button", type: "button", onclick: clearQuery, text: "查看全部艺人" }));
  const el = h("section", { class: "view" }, banner, tools, notices, grid, empty);
  switchLayout(false);

  function switchLayout(list) {
    setChecked(gridButton, !list);
    setChecked(listButton, list);
    grid.classList.toggle("compact", list);
  }

  function clearQuery() {
    search.value = "";
    update();
    search.focus();
  }

  function shortcutKey(event) {
    if (el.hidden || event.defaultPrevented || event.isComposing || event.ctrlKey || event.altKey || event.metaKey) return;
    if (event.key === "/" && document.activeElement !== search && !document.querySelector("dialog[open]")) {
      event.preventDefault();
      search.focus();
    } else if (event.key === "Escape" && document.activeElement === search && search.value) {
      event.preventDefault();
      clearQuery();
    }
  }
  window.addEventListener("keydown", shortcutKey);

  function tile(artist) {
    return h("button", { class: "artist-tile", type: "button", onclick: () => open(artist) },
      artwork("avatar", "artists"), h("span", { class: "artist-name" }), icon("right"));
  }

  function updateTile(element, artist) {
    setArtwork(element, artist.avatarUri);
    element.querySelector(".artist-name").textContent = artist.name;
    element.title = artist.name;
  }

  function update() {
    const { artists, catalogLoading, catalogErrors } = state;
    const filtered = filterArtists(artists, search.value);
    count.textContent = !artists.length && catalogLoading ? "正在读取艺人…" : `共 ${artists.length} 位艺人`;
    clear.hidden = !search.value;
    shortcut.hidden = !!search.value;
    const result = filtered === artists ? "" : `${filtered.length} 位`;
    if (matches.textContent !== result) matches.textContent = result;
    empty.hidden = !!filtered.length || !artists.length || catalogLoading;
    fill(notices,
      catalogErrors.size
        ? notice(`部分来源暂时无法读取：${[...catalogErrors].map(([name, error]) => `${name}（${error}）`).join("；")}`,
          catalogLoading ? null : refreshCatalog)
        : null,
      !artists.length && !catalogLoading && !catalogErrors.size
        ? notice("尚无可显示的公开艺人。", refreshCatalog, false) : null);
    if (!artists.length && catalogLoading) {
      if (!grid.querySelector(".skeleton")) {
        fill(grid, Array.from({ length: 14 }, () => h("div", { class: "artist-tile skeleton", "aria-hidden": "true" },
          h("span", { class: "avatar" }), h("span", { class: "bar" }))));
      }
      return;
    }
    grid.querySelectorAll(".skeleton").forEach((element) => element.remove());
    syncList(grid, filtered, (artist) => artist.key, tile, updateTile);
  }

  return { el, update, title: () => null, destroy: () => window.removeEventListener("keydown", shortcutKey) };
}
