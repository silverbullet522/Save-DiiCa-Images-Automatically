// Routes, top bar, bottom dock and dialogs. Routes are hash links, so any page can be opened
// or reloaded directly. Gallery links stay unchanged. Draws use #/draw/a/…/p/…[/album|history].
import { fill, h, icon, iconButton, setChecked } from "./dom.js";
import {
  cancelDownload, chooseFolder, dismissDownload, restoreFolder, save, setMode, status,
} from "./download.js";
import { canPickFolder } from "./storage.js";
import { book, loadBook, preferenceChanged, refreshCatalog, state, subscribe } from "./state.js";
import { artistsView } from "./views/artists.js";
import { detailView } from "./views/detail.js";
import { drawView } from "./views/draw.js";
import { packsView } from "./views/packs.js";
import { previewView } from "./views/preview.js";

const enc = encodeURIComponent;
const dec = (value) => (value == null ? null : decodeURIComponent(value));

function parse(hash) {
  const play = /^#\/draw(?:\/a\/([^/]+)(?:\/p\/([^/]+)(?:\/(album|history))?)?)?\/?$/.exec(hash);
  if (play) return { drawMode: true, artistKey: dec(play[1]), packId: dec(play[2]), section: play[3] ?? null };
  const match = /^#\/a\/([^/]+)(?:\/p\/([^/]+)(?:\/c\/([^/]+))?)?\/?$/.exec(hash);
  if (!match) return { artistKey: null, packId: null, itemId: null };
  return { artistKey: dec(match[1]), packId: dec(match[2]), itemId: dec(match[3]) };
}

function linkTo({ artistKey, packId, itemId, drawMode, section }) {
  const home = drawMode ? "#/draw" : "#";
  if (!artistKey) return drawMode ? home : "#/";
  const artist = `${home}/a/${enc(artistKey)}`;
  if (!packId) return artist;
  const suffix = drawMode && section ? `/${section}` : itemId ? `/c/${enc(itemId)}` : "";
  return `${artist}/p/${enc(packId)}${suffix}`;
}

let depth = history.state?.depth ?? 0;
history.scrollRestoration = "manual";

function navigate(route, replace = false) {
  const hash = linkTo(route);
  if (replace) history.replaceState({ depth }, "", hash);
  else {
    depth += 1;
    history.pushState({ depth }, "", hash);
  }
  render();
}

// Only the current hand and owned-card preview are transient.
function openResult(slot) {
  depth += 1;
  history.pushState({ depth, slot }, "", location.href);
  render();
}

function back() {
  const route = parse(location.hash);
  if (depth > 0) history.back();
  else if (route.drawMode) navigate({ drawMode: true, artistKey: route.packId ? route.artistKey : null,
    packId: route.section ? route.packId : null }, true);
  else navigate({ artistKey: route.itemId || route.packId ? route.artistKey : null, packId: route.itemId ? route.packId : null }, true);
}

window.addEventListener("popstate", (event) => {
  depth = event.state?.depth ?? 0;
  render();
});

// ---- top bar ---------------------------------------------------------------------------
const main = document.getElementById("main");
const topbar = document.getElementById("topbar");
const backButton = iconButton("back", "返回", back);
const logo = h("img", { class: "logo", src: "icons/icon-192.png", alt: "" });
const title = h("span", { class: "topbar-title" });
const installButton = iconButton("install", "安装应用", installApp, { hidden: true });
const refreshButton = iconButton("refresh", "刷新列表", refreshCatalog);
const saveButton = iconButton("folder", "保存位置", openSaveDialog);
const themeControl = themePicker();
const storageNotice = h("p", {
  class: "storage-notice", hidden: true, role: "status", text: "浏览器无法保存偏好设置，这次更改仅在当前页面生效。",
});
refreshButton.classList.add("refresh");
installButton.append(h("span", { text: "安装应用" }));
saveButton.classList.add("save-location");
saveButton.append(h("span", { text: "保存位置" }));
topbar.append(h("div", { class: "topbar-inner" },
  backButton, logo, title, h("span", { class: "grow" }), installButton, refreshButton, themeControl, saveButton),
  storageNotice);

function themePicker() {
  const system = matchMedia("(prefers-color-scheme: dark)");
  const modes = { light: ["sun", "日间"], dark: ["moon", "夜间"], system: ["system", "跟随系统"] };
  const panel = h("div", { id: "themes", class: "theme-panel", role: "group", "aria-label": "主题", hidden: true });
  const trigger = iconButton("sun", "切换主题", () => open(panel.hidden), { "aria-controls": "themes", "aria-expanded": "false" });
  const picker = h("div", { class: "theme-control" }, trigger, panel);
  for (const [key, [symbol, label]] of Object.entries(modes)) {
    panel.append(h("button", { type: "button", value: key, onclick: () => {
      preferenceChanged(state.preferences.setTheme(key));
      apply();
      open(false);
      trigger.focus();
    } }, icon(symbol), label, icon("check")));
  }
  function open(visible) {
    panel.hidden = !visible;
    trigger.setAttribute("aria-expanded", String(visible));
  }
  function apply() {
    const theme = state.preferences.resolvedTheme(system.matches);
    document.documentElement.dataset.theme = theme;
    document.querySelector('meta[name="theme-color"]').content = theme === "dark" ? "#121424" : "#faf8ff";
    fill(trigger, icon(modes[theme][0]));
    trigger.title = `切换主题（${modes[state.preferences.theme][1]}）`;
    for (const choice of panel.children) setChecked(choice, choice.value === state.preferences.theme);
  }
  system.addEventListener("change", apply);
  document.addEventListener("pointerdown", (event) => {
    if (!panel.hidden && !picker.contains(event.target)) open(false);
  });
  picker.addEventListener("focusout", (event) => {
    if (event.relatedTarget && !picker.contains(event.relatedTarget)) open(false);
  });
  picker.addEventListener("keydown", (event) => {
    if (event.key === "Escape") {
      open(false);
      trigger.focus();
    }
  });
  apply();
  return picker;
}

// ---- dock: selection actions and download progress --------------------------------------
const dock = document.getElementById("dock");
const selection = h("div", { class: "dock-selection" });
const progressFill = h("span", { class: "progress-fill" });
const progressBar = h("span", { class: "progress", role: "progressbar", "aria-label": "下载进度" }, progressFill);
const statusText = h("span", { class: "status-text" });
const statusCount = h("span", { class: "status-count" });
const statusActions = h("span", { class: "status-actions" });
const cancel = h("button", { class: "text-button", type: "button", text: "取消", onclick: cancelDownload });
const failures = h("button", { class: "text-button", type: "button", text: "查看失败", onclick: openFailures });
const dismiss = h("button", { class: "text-button", type: "button", text: "关闭", onclick: dismissDownload });
statusActions.append(cancel, failures, dismiss);
const statusRow = h("div", { class: "download-status" },
  progressBar, h("div", { class: "status-line" }, statusText, statusCount, statusActions));
dock.append(h("div", { class: "dock-inner" }, selection, statusRow));
new ResizeObserver(() => {
  document.documentElement.style.setProperty("--dock-height", `${dock.hidden ? 0 : dock.offsetHeight}px`);
}).observe(dock);

function updateDock(view) {
  const bar = view?.bar ?? null;
  if (selection.firstChild !== bar) fill(selection, bar);
  selection.hidden = !bar;
  statusRow.hidden = !status.message;
  if (status.message) {
    statusText.textContent = status.message;
    statusText.title = status.message;
    statusCount.textContent = status.running && status.total > 0 ? `${status.done} / ${status.total}` : "";
    progressBar.hidden = !status.running;
    progressBar.classList.toggle("indeterminate", status.running && status.total === 0);
    const percent = status.total > 0 ? Math.min(100, status.done / status.total * 100) : 0;
    progressFill.style.width = `${percent}%`;
    if (status.total > 0) progressBar.setAttribute("aria-valuenow", Math.round(percent));
    else progressBar.removeAttribute("aria-valuenow");
    cancel.hidden = !status.running;
    failures.hidden = status.running || !status.failures.length;
    dismiss.hidden = status.running;
    statusRow.classList.toggle("finished", !status.running);
  }
  dock.hidden = selection.hidden && statusRow.hidden;
  document.documentElement.style.setProperty("--dock-height", `${dock.hidden ? 0 : dock.offsetHeight}px`);
}

// ---- views -----------------------------------------------------------------------------
const views = new Map();
let shown = null;
let draw = null;
let drawTrigger = null;
let preview = null;
let previewTrigger = null;

function viewFor(key, make) {
  let view = views.get(key);
  if (!view) {
    view = make();
    view.key = key;
    view.scrollY = 0;
    view.el.hidden = true;
    main.append(view.el);
    views.set(key, view);
  }
  return view;
}

function render() {
  const route = parse(location.hash);
  if (route.drawMode && !book.ready && !book.error) loadBook();
  const chain = ["artists"];
  if (route.artistKey) chain.push(`packs|${route.drawMode ? "draw" : "view"}|${route.artistKey}`);
  if (!route.drawMode && route.artistKey && route.packId) chain.push(`detail|${route.artistKey}|${route.packId}`);
  for (const [key, view] of views) {
    if (!chain.includes(key)) {
      view.destroy?.();
      view.el.remove();
      views.delete(key);
    }
  }
  const key = chain.at(-1);
  const view = viewFor(key, () => {
    if (key === "artists") return artistsView({
      switchMode: (drawMode) => navigate({ drawMode }),
      open: (artist) => navigate({ drawMode: parse(location.hash).drawMode, artistKey: artist.key }),
    });
    if (key.startsWith("packs|")) {
      return packsView({ artistKey: route.artistKey, drawMode: route.drawMode,
        openPack: (pack, section) => navigate({ drawMode: route.drawMode, artistKey: route.artistKey,
          packId: pack.id, section }) });
    }
    return detailView({
      artistKey: route.artistKey,
      packId: route.packId,
      openCard: (item) => navigate({ ...route, itemId: item.id }),
    });
  });
  if (shown !== view) {
    if (shown && views.has(shown.key)) {
      shown.scrollY = window.scrollY;
      shown.trigger = document.activeElement;
      shown.el.hidden = true;
    }
    view.el.hidden = false;
    shown = view;
    view.update(!!route.drawMode);
    window.scrollTo(0, view.scrollY);
    if (view.trigger && view.el.contains(view.trigger)) view.trigger.focus({ preventScroll: true });
  }

  const { slot } = history.state ?? {};
  const drawKey = route.drawMode && route.packId ? `${route.artistKey}|${route.packId}` : null;
  if (draw && draw.key !== drawKey) {
    draw.destroy();
    draw.el.remove();
    draw = null;
  }
  if (drawKey && !draw) {
    drawTrigger = document.activeElement;
    draw = drawView({ artistKey: route.artistKey, packId: route.packId, close: back, openResult,
      openSection: (section) => navigate({ ...route, section }) });
    draw.key = drawKey;
    document.body.append(draw.el);
    draw.el.querySelector(".draw-close").focus({ preventScroll: true });
  }
  draw?.setSection(route.section);
  const resultItems = slot && draw?.slots.some((item) => item.id === slot) ? draw.slots : null;
  // A forward entry may reference an old hand after a new draw or a reload. Return to its pool.
  if (draw && slot && !resultItems) {
    back();
    return;
  }
  const previewKey = resultItems ? `draw|${drawKey}` : route.itemId ? `${route.artistKey}|${route.packId}` : null;
  if (preview && preview.key !== previewKey) {
    preview.destroy();
    preview.el.remove();
    preview = null;
  }
  if (previewKey && !preview) {
    previewTrigger = document.activeElement;
    preview = previewView({
      artistKey: route.artistKey,
      packId: route.packId,
      itemId: resultItems ? slot : route.itemId,
      resultItems,
      close: back,
      onItem: (itemId) => resultItems
        ? history.replaceState({ depth, slot: itemId }, "", location.href)
        : history.replaceState({ depth }, "", linkTo({ ...parse(location.hash), itemId })),
    });
    preview.key = previewKey;
    document.body.append(preview.el);
    preview.el.querySelector("button").focus({ preventScroll: true });
  }
  if (draw) draw.el.inert = !!preview;
  for (const content of [main, topbar, dock]) content.inert = !!(preview || draw);
  if (!preview && previewTrigger) {
    previewTrigger.focus({ preventScroll: true });
    previewTrigger = null;
  }
  if (!draw && drawTrigger) {
    drawTrigger.focus({ preventScroll: true });
    drawTrigger = null;
  }
  document.documentElement.classList.toggle("preview-open", !!(preview || draw));
  update();
}

function update() {
  const route = parse(location.hash);
  const atRoot = !route.artistKey;
  backButton.hidden = atRoot;
  logo.hidden = !atRoot;
  refreshButton.hidden = !atRoot;
  refreshButton.disabled = state.catalogLoading;
  saveButton.hidden = !!route.drawMode;
  storageNotice.hidden = !state.temporaryPreferences;
  title.textContent = atRoot ? "DiiCa 图鉴" : shown?.title() ?? "";
  title.classList.toggle("brand", atRoot);
  const drawTitle = { album: "抽卡图鉴", history: "抽卡记录" }[route.section] ?? "星光抽卡";
  document.title = route.drawMode ? `${drawTitle} - DiiCa`
    : atRoot || !title.textContent ? "DiiCa 图鉴" : `${title.textContent} - DiiCa 图鉴`;
  shown?.update(!!route.drawMode);
  draw?.update();
  preview?.update();
  updateDock(shown);
}

subscribe(update);

// ---- dialogs ---------------------------------------------------------------------------
function dialog(heading, ...content) {
  const element = h("dialog", { class: "sheet", "aria-label": heading },
    h("h2", { class: "dialog-title", text: heading }), ...content,
    h("form", { method: "dialog", class: "dialog-actions" }, h("button", { class: "button", text: "关闭" })));
  element.addEventListener("close", () => element.remove());
  document.body.append(element);
  element.showModal();
  return element;
}

function openSaveDialog() {
  if (!canPickFolder()) {
    dialog("保存位置", h("p", { class: "dialog-text", text: "每个卡包保存为一个 ZIP 文件，解压后为 艺人/[公开日期]卡包名 文件夹。" }));
    return;
  }
  const folderName = h("span", { class: "muted" });
  const option = (mode, label, ...extra) => h("label", { class: "option" },
    h("input", { type: "radio", name: "save-mode", value: mode, checked: save.mode === mode, onchange: () => setMode(mode) }),
    h("span", { class: "option-text" }, h("span", { text: label }), ...extra));
  const choose = h("button", { class: "button outline small", type: "button", text: "选择文件夹",
    onclick: async () => {
      if (await chooseFolder()) refresh();
    } });
  const element = dialog("保存位置",
    option("folder", "保存到文件夹", folderName, choose),
    option("zip", "每个卡包下载为 ZIP"));
  const refresh = () => {
    folderName.textContent = save.folder ? save.folder.name : "未选择";
    element.querySelectorAll("input").forEach((input) => { input.checked = input.value === save.mode; });
  };
  refresh();
}

function openFailures() {
  dialog("部分图片未下载", h("ul", { class: "failure-list" }, status.failures.map((line) => h("li", { text: line }))));
}

// ---- install and offline shell ------------------------------------------------------------
let installPrompt = null;
window.addEventListener("beforeinstallprompt", (event) => {
  event.preventDefault();
  installPrompt = event;
  installButton.hidden = false;
});
window.addEventListener("appinstalled", () => {
  installPrompt = null;
  installButton.hidden = true;
});
async function installApp() {
  if (!installPrompt) return;
  installPrompt.prompt();
  await installPrompt.userChoice.catch(() => null);
  installPrompt = null;
  installButton.hidden = true;
}

window.addEventListener("beforeunload", (event) => {
  if (status.running) event.preventDefault();
});

if ("serviceWorker" in navigator) {
  navigator.serviceWorker.register("./sw.js").catch(() => {});
}

window.addEventListener("online", () => {
  if (!state.artists.length && !state.catalogLoading) refreshCatalog();
});
window.addEventListener("focus", () => {
  if (parse(location.hash).drawMode) loadBook();
});

restoreFolder();
render();
refreshCatalog();
