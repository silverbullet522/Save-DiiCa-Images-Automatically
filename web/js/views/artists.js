// 艺人: avatars of every artist; no pack counts, packs are read when an artist is opened.
import { fill, h, notice, syncList } from "../dom.js";
import { refreshCatalog, state } from "../state.js";

export function artistsView({ open }) {
  const subtitle = h("p", { class: "section-subtitle" });
  const notices = h("div", { class: "notices" });
  const grid = h("div", { class: "artist-grid" });
  const el = h("section", { class: "view" },
    h("div", { class: "section-head" }, h("h1", { class: "section-title", text: "艺人" }), subtitle),
    notices, grid);

  function tile(artist) {
    const image = h("img", { alt: "", loading: "lazy", decoding: "async" });
    image.addEventListener("error", () => image.classList.add("missing"));
    return h("a", { class: "artist-tile", href: "#", onclick: (event) => { event.preventDefault(); open(artist); } },
      h("span", { class: "avatar" }, image),
      h("span", { class: "artist-name" }));
  }

  function updateTile(element, artist) {
    const image = element.querySelector("img");
    if (artist.avatarUri && image.getAttribute("src") !== artist.avatarUri) image.src = artist.avatarUri;
    element.querySelector(".artist-name").textContent = artist.name;
    element.title = artist.name;
  }

  function update() {
    const { artists, catalogLoading, catalogErrors } = state;
    subtitle.textContent = artists.length ? `${artists.length} 位` : catalogLoading ? "正在读取公开艺人…" : "";
    fill(notices,
      catalogErrors.size
        ? notice(`部分来源暂时无法读取：${[...catalogErrors].map(([name, error]) => `${name}（${error}）`).join("；")}`,
          catalogLoading ? null : refreshCatalog)
        : null,
      !artists.length && !catalogLoading && !catalogErrors.size
        ? notice("尚无可显示的公开艺人。", refreshCatalog, false) : null);
    if (!artists.length && catalogLoading) {
      if (!grid.querySelector(".skeleton")) {
        fill(grid, Array.from({ length: 12 }, () => h("div", { class: "artist-tile skeleton" },
          h("span", { class: "avatar" }), h("span", { class: "bar" }))));
      }
      return;
    }
    grid.querySelectorAll(".skeleton").forEach((element) => element.remove());
    syncList(grid, artists, (artist) => artist.key, tile, updateTile);
  }

  return { el, update, title: () => null };
}
