// Small DOM helpers: element builder, inline icons and keyed list updates.

/** h("div", { class: "x", onclick: fn, text: "…" }, child, …) */
export function h(tag, props = {}, ...children) {
  const element = document.createElement(tag);
  for (const [name, value] of Object.entries(props ?? {})) {
    if (value == null || value === false) continue;
    if (name === "class") element.className = value;
    else if (name === "text") element.textContent = value;
    else if (name === "style" && typeof value === "object") Object.assign(element.style, value);
    else if (name === "dataset") Object.assign(element.dataset, value);
    else if (name.startsWith("on")) element.addEventListener(name.slice(2), value);
    else if (value === true) element.setAttribute(name, "");
    else element.setAttribute(name, value);
  }
  append(element, children);
  return element;
}

function append(element, children) {
  for (const child of children.flat(Infinity)) {
    if (child == null || child === false) continue;
    element.append(child instanceof Node ? child : document.createTextNode(String(child)));
  }
}

/** Replace an element's children. */
export function fill(element, ...children) {
  element.replaceChildren();
  append(element, children);
  return element;
}

// Custom icons in the same 24px view box. All but the four-point star use round strokes.
const PATHS = {
  photo: "M5 3h14a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2Zm-2 14 6-6 7 7m-3-3 4-4 4 4M17 7.5a1.5 1.5 0 1 1-3 0 1.5 1.5 0 0 1 3 0Z",
  album: "M12 6c-3-2-6-2-10-1v14c4-1 7-1 10 1 3-2 6-2 10-1V5c-4-1-7-1-10 1Zm0 0v14M5 9h3m-3 4h3m8-2h3",
  history: "M3 11a9 9 0 1 1 2 7M3 5v6h6m3-4v6l3 2",
  sound: "M3 9h4l5-4v14l-5-4H3Zm13-1c2 2 2 6 0 8m3-11c4 4 4 10 0 14",
  mute: "M3 9h4l5-4v14l-5-4H3Zm13 0 6 6m0-6-6 6",
  lock: "M6 10h12a2 2 0 0 1 2 2v7a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-7a2 2 0 0 1 2-2Zm2 0V7a4 4 0 0 1 8 0v3m-4 5v2",
  back: "M20 12H4m7-7-7 7 7 7",
  refresh: "M4 10a8 8 0 0 1 13.8-3.4L20 9m0-5v5h-5m5 5a8 8 0 0 1-13.8 3.4L4 15m0 5v-5h5",
  folder: "M3 8V6a2 2 0 0 1 2-2h4l2.5 3H19a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V8m0 2h18",
  check: "M5 12l4 4 10-10",
  left: "M15 6l-6 6 6 6",
  right: "M9 6l6 6-6 6",
  plus: "M5 12h14M12 5v14",
  minus: "M5 12h14",
  fit: "M9 4H4v5m0 6v5h5m6 0h5v-5m0-6V4h-5",
  close: "M6 6l12 12m0-12L6 18",
  download: "M12 3v12m-5-5 5 5 5-5M4 16v2a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2v-2",
  install: "M8 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-3M16 3v10m-5-5 5 5 5-5",
  search: "M17.5 10.5a7 7 0 1 1-14 0 7 7 0 0 1 14 0ZM16 16l5 5",
  grid: "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h6v6h-6z",
  list: "M4 6h1m4 0h11M4 12h1m4 0h11M4 18h1m4 0h11",
  artists: "M13 8a4 4 0 1 1-8 0 4 4 0 0 1 8 0ZM2 20v-1a5 5 0 0 1 5-4h4a5 5 0 0 1 5 4v1m1-15a3.7 3.7 0 0 1 0 7m1 3a5 5 0 0 1 4 5",
  heart: "M12 21C9 18.7 2 14.3 2 8.6a5.4 5.4 0 0 1 10-2.7 5.4 5.4 0 0 1 10 2.7C22 14.3 15 18.7 12 21Z",
  sun: "M17 12a5 5 0 1 1-10 0 5 5 0 1 1 10 0ZM12 1.5v2m0 17v2M1.5 12h2m17 0h2M4.6 4.6 6 6m12 12 1.4 1.4m0-14.8L18 6M6 18l-1.4 1.4",
  moon: "M21 14.2A9.2 9.2 0 1 1 9.8 3 8.2 8.2 0 0 0 21 14.2ZM17.5 3v5M15 5.5h5",
  system: "M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2Zm7 13v4m-4 0h8",
  audio: "M10 17V5l10-2v12M10 17a3.5 3 0 1 1-7 0 3.5 3 0 0 1 7 0Zm10-2a3.5 3 0 1 1-7 0 3.5 3 0 0 1 7 0Z",
  video: "M4 5h10a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H4a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2Zm12 5 6-4v12l-6-4",
  calendar: "M5 5h14a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2Zm2-2v4m10-4v4m-14 3h18",
  cards: "M8 8a2 2 0 0 1 2-2h9a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2zM4 17 2.5 6a2 2 0 0 1 1.8-2.4L14 2",
  flip: "M4 9a8.5 8.5 0 0 1 16 0m0-5v5h-5M20 15a8.5 8.5 0 0 1-16 0m0 5v-5h5M12 9v6",
  rotate: "M20 9a8.5 8.5 0 1 0 0 6M20 4v5h-5M10 9v5h5",
  star: "M12 0C14 8 16 10 24 12C16 14 14 16 12 24C10 16 8 14 0 12C8 10 10 8 12 0Z",
};

export function icon(name) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("aria-hidden", "true");
  svg.setAttribute("class", name === "star" ? "icon star" : "icon");
  const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
  path.setAttribute("d", PATHS[name]);
  svg.append(path);
  return svg;
}

export function iconButton(name, label, onclick, extra = {}) {
  return h("button", { class: "icon-button", type: "button", title: label, "aria-label": label, onclick, ...extra }, icon(name));
}

export function drawButton(open, title = "") {
  return h("button", { type: "button", class: "draw-launch", "aria-haspopup": "dialog", onclick: open,
    "aria-label": title ? `开始抽卡 · ${title}` : null }, icon("star"), "开始抽卡");
}

/**
 * Keep parent's children in the order of items, reusing elements by key so images are not
 * reloaded: create(item) builds one, update(element, item) refreshes it.
 */
export function syncList(parent, items, keyOf, create, update) {
  const existing = new Map();
  for (const child of [...parent.children]) {
    if (child.dataset.key != null) existing.set(child.dataset.key, child);
  }
  let cursor = parent.firstElementChild;
  for (const item of items) {
    const key = String(keyOf(item));
    let element = existing.get(key);
    if (element) existing.delete(key);
    else {
      element = create(item);
      element.dataset.key = key;
    }
    update?.(element, item);
    if (element !== cursor) parent.insertBefore(element, cursor);
    else cursor = cursor.nextElementSibling;
  }
  for (const element of existing.values()) element.remove();
}

/** A selection circle, as in the Android app; filled pink when selected. */
export function checkCircle(onToggle, label) {
  return h("button", {
    class: "check", type: "button", "aria-pressed": "false", "aria-label": label, title: label,
    onclick: (event) => {
      event.stopPropagation();
      event.preventDefault();
      onToggle();
    },
  }, icon("check"));
}

export function setChecked(button, checked) {
  button.setAttribute("aria-pressed", String(checked));
}

/** Separate from the navigation button so keyboard and touch targets don't overlap. */
export function favoriteButton(toggle, showText = false) {
  const button = iconButton("heart", "收藏艺人", toggle, { class: "favorite", "aria-pressed": "false" });
  if (showText) button.append(h("span"));
  return button;
}

export function updateFavorite(button, name, favorite) {
  setChecked(button, favorite);
  button.setAttribute("aria-label", `收藏艺人 ${name}`);
  button.title = `${favorite ? "取消收藏" : "收藏"} ${name}`;
  const label = button.querySelector("span");
  if (label) label.textContent = favorite ? "已收藏" : "收藏";
}

/** An alert or plain notice with an optional retry button. */
export function notice(message, onRetry = null, alert = true) {
  return h("div", { class: `notice${alert ? " alert" : ""}`, role: alert ? "alert" : null },
    alert ? h("span", { class: "dot" }) : null,
    h("span", { class: "notice-text", text: message }),
    onRetry ? h("button", { class: "text-button", type: "button", text: "重试", onclick: onRetry }) : null);
}

export const spinner = (small = false) => h("span", { class: small ? "spinner small" : "spinner", role: "progressbar", "aria-label": "加载中" });

/** Keep the gallery navigable when a CDN image is unavailable. */
export function artwork(className, fallback = "cards", lazy = true) {
  const image = h("img", { alt: "", decoding: "async", loading: lazy ? "lazy" : "eager" });
  image.addEventListener("error", () => image.classList.add("missing"));
  image.addEventListener("load", () => {
    image.classList.remove("missing");
    image.classList.add("loaded");
  });
  image.addEventListener("animationend", () => image.classList.remove("loaded"));
  return h("span", { class: className }, icon(fallback), image);
}

export function setArtwork(element, uri) {
  const image = element.querySelector("img");
  if (!uri) image.removeAttribute("src");
  else if (image.getAttribute("src") !== uri) image.src = uri;
}

/** The pack and card screens share the same selection and download controls. */
export function selectionBar({ clear, downloadSelected, downloadAll }) {
  const text = h("span", { class: "selection-text", role: "status" });
  const reset = h("button", { type: "button", class: "text-button", text: "清空选择", onclick: clear });
  const selected = h("button", { class: "button", type: "button", onclick: downloadSelected }, icon("download"), "下载已选");
  const all = h("button", { class: "button", type: "button", onclick: downloadAll }, icon("download"), "全部下载");
  const el = h("div", { class: "selection-bar" },
    h("div", { class: "selection-summary" }, text, reset), h("div", { class: "actions" }, selected, all));
  function update(label, chosen, available, busy) {
    if (text.textContent !== label) text.textContent = label;
    reset.hidden = !chosen;
    selected.disabled = !chosen || busy;
    all.disabled = !available || busy;
    all.classList.toggle("outline", !!chosen);
  }
  return { el, update };
}
