// The root view stays mounted below packs and details, preserving search and scroll on return.
import { artistResults } from "../catalog.js";
import { animate, arrangeArtists } from "../motion.js";
import {
  artwork, favoriteButton, fill, h, icon, iconButton, notice, setArtwork, setChecked, syncList, updateFavorite,
} from "../dom.js";
import { book, drawArtists, loadBook, preferenceChanged, refreshCatalog, state, toggleFavorite } from "../state.js";

export function artistsView({ open, switchMode }) {
  const { preferences } = state;
  let drawMode = false;
  const count = h("span");
  function ticket(play) {
    const mode = play ? "draw" : "gallery";
    const title = play ? "星光抽卡" : "看图图鉴";
    return h("button", { class: `collection-banner mode-${mode}`, type: "button", "aria-label": title,
      onclick: () => { if (drawMode !== play) switchMode(play); } },
      play ? h("span", { class: "mode-fan", "aria-hidden": "true" },
        ["ur", "sealed", "limited"].map((code) => h("img", { src: `icons/draw/${code}.webp`, alt: "" })))
        : h("span", { class: "stage-art", "aria-hidden": "true" }),
      h("span", { class: "ticket-stub", "aria-hidden": "true" },
        icon("star"), h("span", { class: "barcode" }), icon("star")),
      h("span", { class: "star-trail", "aria-hidden": "true" },
        icon("star"), icon("star"), icon("star"), icon("star"), icon("star")),
      h("span", { class: "banner-copy" },
        h("span", { class: "eyebrow", lang: "en" }, icon("star"), play ? "STAR DRAW" : "DiiCa LIVE"),
        h("span", { class: "mode-title", text: title }),
        h("span", { class: "mode-caption" }, icon(play ? "album" : "photo"), play ? "模拟抽卡 · 收集卡片" : "浏览卡片 · 保存原图")),
      h("span", { class: "mode-check" }, icon("check")));
  }
  const gallery = ticket(false);
  const draw = ticket(true);
  const banner = h("nav", { class: "mode-choices", "aria-label": "选择模式" }, gallery, draw);
  const prompt = h("h1");
  const headline = h("div", { class: "artist-headline" }, icon("star"), prompt, count);

  let favoritesOnly = false;
  const allCount = h("span");
  const favoriteCount = h("span");
  const allButton = h("button", { type: "button", onclick: () => filter(false) }, "全部", allCount);
  const favoritesButton = h("button", { type: "button", onclick: () => filter(true) }, icon("heart"), "收藏", favoriteCount);
  const search = h("input", {
    type: "search", placeholder: "搜索艺人", "aria-label": "搜索艺人", "aria-keyshortcuts": "/",
    autocomplete: "off", spellcheck: "false", enterkeyhint: "search", oninput: update,
  });
  const clear = iconButton("close", "清空搜索", clearQuery, { hidden: true });
  const shortcut = h("kbd", { text: "/", "aria-hidden": "true" });
  const matches = h("span", { class: "matches", role: "status" });
  const gridButton = iconButton("grid", "网格视图", () => changeLayout("grid"));
  const listButton = iconButton("list", "列表视图", () => changeLayout("list"));
  const tools = h("div", { class: "gallery-tools" },
    h("div", { class: "artist-filters", role: "group", "aria-label": "筛选艺人" }, allButton, favoritesButton),
    h("form", { class: "artist-search", role: "search", onsubmit: (event) => {
      event.preventDefault();
      search.blur();
    } }, icon("search"), search, matches, clear, shortcut),
    h("div", { class: "layout-picker", role: "group", "aria-label": "艺人显示方式" }, gridButton, listButton));
  const notices = h("div", { class: "notices" });
  const grid = h("div", { class: "artist-grid" });
  const emptyTitle = h("h2", { role: "status" });
  const emptyHint = h("p");
  const reset = h("button", { class: "button", type: "button" });
  const empty = h("div", { class: "search-empty", hidden: true },
    h("div", { class: "empty-art", "aria-hidden": "true" }, icon("star"), icon("heart"), icon("search"), icon("star")),
    emptyTitle, emptyHint, reset);
  const el = h("section", { class: "view" }, banner, headline, tools, notices, grid, empty);

  function filter(favorites) {
    if (favoritesOnly === favorites) return;
    favoritesOnly = favorites;
    update();
    animate(grid, [{ opacity: .45, transform: "translateY(7px)" }, { opacity: 1, transform: "none" }], { duration: 230 });
  }

  function changeLayout(layout) {
    preferenceChanged(preferences.setLayout(layout));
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
    return h("article", { class: "artist-tile" },
      h("button", { class: "artist-link", type: "button", onclick: () => open(artist) },
        artwork("avatar", "artists"), h("span", { class: "artist-name" })),
      favoriteButton(() => toggleFavorite(artist.key)));
  }

  function updateTile(element, artist) {
    setArtwork(element, artist.avatarUri);
    element.querySelector(".artist-name").textContent = artist.name;
    element.querySelector(".artist-link").title = artist.name;
    updateFavorite(element.querySelector(".favorite"), artist.name, preferences.isFavorite(artist.key));
  }

  function updateEmpty(hasSearch, matchesElsewhere) {
    const firstFavorite = favoritesOnly && !hasSearch;
    empty.classList.toggle("first-favorite", firstFavorite);
    if (firstFavorite && preferences.favoriteCount) {
      emptyTitle.textContent = "收藏的艺人暂时未显示";
      emptyHint.textContent = "本机收藏已保留，可以刷新艺人列表再试。";
      reset.textContent = "刷新列表";
      reset.onclick = refreshCatalog;
      return;
    }
    emptyTitle.textContent = firstFavorite ? "还没有收藏的艺人" : "没有找到匹配的艺人";
    emptyHint.textContent = firstFavorite ? "点击艺人的爱心，就能在这里找到他们。"
      : matchesElsewhere ? "全部艺人里有匹配的结果。" : "换个名字试试，或清空搜索。";
    if (firstFavorite || matchesElsewhere) {
      reset.textContent = firstFavorite ? "浏览全部艺人" : "在全部艺人中查找";
      reset.onclick = () => {
        filter(false);
        allButton.focus();
      };
    } else {
      reset.textContent = "清空搜索";
      reset.onclick = clearQuery;
    }
  }

  function update(mode) {
    if (typeof mode === "boolean") drawMode = mode;
    setChecked(gallery, !drawMode);
    setChecked(draw, drawMode);
    prompt.textContent = drawMode ? "选择抽卡艺人" : "艺人图鉴";
    const { catalogLoading, catalogErrors } = state;
    const artists = drawMode ? drawArtists() : state.artists;
    const { all, favorites } = artistResults(artists, search.value, preferences);
    const filtered = favoritesOnly ? favorites : all;
    const list = preferences.layout === "list";
    setChecked(gridButton, !list);
    setChecked(listButton, list);
    arrangeArtists(grid, list);
    setChecked(allButton, !favoritesOnly);
    setChecked(favoritesButton, favoritesOnly);
    allCount.textContent = all.length;
    favoriteCount.textContent = favorites.length;
    count.textContent = !artists.length && catalogLoading ? "正在读取艺人…" : `共 ${artists.length} 位艺人`;
    clear.hidden = !search.value;
    shortcut.hidden = !!search.value;
    const result = all === artists ? "" : `${filtered.length} 位`;
    if (matches.textContent !== result) matches.textContent = result;
    empty.hidden = !!filtered.length || !artists.length || catalogLoading;
    if (!empty.hidden) updateEmpty(all !== artists, all.length > 0 && favoritesOnly);
    fill(notices,
      drawMode && book.error ? notice(book.error, loadBook) : null,
      catalogErrors.size
        ? notice(`部分来源暂时无法读取：${[...catalogErrors].map(([name, error]) => `${name}（${error}）`).join("；")}`,
          catalogLoading ? null : refreshCatalog)
        : null,
      !artists.length && !catalogLoading && !catalogErrors.size
        ? notice("尚无可显示的公开艺人。", refreshCatalog, false) : null);
    if (!artists.length && catalogLoading) {
      if (!grid.querySelector(".skeleton")) {
        fill(grid, Array.from({ length: 14 }, () => h("div", { class: "artist-tile skeleton", "aria-hidden": "true" },
          h("div", { class: "artist-link" }, h("span", { class: "avatar" }), h("span", { class: "bar" })))));
      }
      return;
    }
    grid.querySelectorAll(".skeleton").forEach((element) => element.remove());
    const active = document.activeElement;
    const focusedIndex = grid.contains(active) ? [...grid.children].indexOf(active.closest(".artist-tile")) : -1;
    syncList(grid, filtered, (artist) => artist.key, tile, updateTile);
    if (focusedIndex >= 0 && !active.isConnected) {
      // Removing a favorite from the filtered view should not strand keyboard focus on the body.
      const next = grid.children[Math.min(focusedIndex, grid.children.length - 1)];
      (next?.querySelector(".favorite") ?? favoritesButton).focus();
    }
  }

  return { el, update, title: () => null, destroy: () => window.removeEventListener("keydown", shortcutKey) };
}
