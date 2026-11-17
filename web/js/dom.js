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

// Material Symbols paths (Apache License 2.0).
const PATHS = {
  back: "M20 11H7.83l5.59-5.59L12 4l-8 8 8 8 1.41-1.41L7.83 13H20v-2z",
  refresh: "M17.65 6.35A7.96 7.96 0 0 0 12 4a8 8 0 1 0 7.73 10h-2.08A6 6 0 1 1 12 6c1.66 0 3.14.69 4.22 1.78L13 11h7V4l-2.35 2.35z",
  folder: "M10 4H4c-1.1 0-2 .9-2 2v12c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z",
  check: "M9 16.17 4.83 12l-1.42 1.41L9 19 21 7l-1.41-1.41z",
  left: "M15.41 7.41 14 6l-6 6 6 6 1.41-1.41L10.83 12z",
  right: "M10 6 8.59 7.41 13.17 12l-4.58 4.59L10 18l6-6z",
  plus: "M19 13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z",
  minus: "M19 13H5v-2h14v2z",
  fit: "M5 15H3v4c0 1.1.9 2 2 2h4v-2H5v-4zM5 5h4V3H5c-1.1 0-2 .9-2 2v4h2V5zm14-2h-4v2h4v4h2V5c0-1.1-.9-2-2-2zm0 16h-4v2h4c1.1 0 2-.9 2-2v-4h-2v4z",
  close: "M19 6.41 17.59 5 12 10.59 6.41 5 5 6.41 10.59 12 5 17.59 6.41 19 12 13.41 17.59 19 19 17.59 13.41 12z",
  install: "M19 9h-4V3H9v6H5l7 7 7-7zM5 18v2h14v-2H5z",
};

export function icon(name) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg");
  svg.setAttribute("viewBox", "0 0 24 24");
  svg.setAttribute("aria-hidden", "true");
  svg.setAttribute("class", "icon");
  const path = document.createElementNS("http://www.w3.org/2000/svg", "path");
  path.setAttribute("d", PATHS[name]);
  svg.append(path);
  return svg;
}

export function iconButton(name, label, onclick, extra = {}) {
  return h("button", { class: "icon-button", type: "button", title: label, "aria-label": label, onclick, ...extra }, icon(name));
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

/** An alert or plain notice with an optional retry button. */
export function notice(message, onRetry = null, alert = true) {
  return h("div", { class: `notice${alert ? " alert" : ""}`, role: alert ? "alert" : null },
    alert ? h("span", { class: "dot" }) : null,
    h("span", { class: "notice-text", text: message }),
    onRetry ? h("button", { class: "text-button", type: "button", text: "重试", onclick: onRetry }) : null);
}

export const spinner = (small = false) => h("span", { class: small ? "spinner small" : "spinner", role: "progressbar", "aria-label": "加载中" });
