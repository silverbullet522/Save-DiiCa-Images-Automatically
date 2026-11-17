// 预览: one card at full size over the pack, with zoom, paging and the card back.
import { KIND_LABELS } from "../catalog.js";
import { h, iconButton, spinner } from "../dom.js";
import {
  artist as findArtist, detailState, filterOf, pack as findPack, packList, requestNextPage, requestPacks, visibleItems,
} from "../state.js";

const ZOOM_STEP = 1.25;

export function previewView({ artistKey, packId, itemId, close, onItem }) {
  let currentId = itemId;
  let showBack = false;

  const image = h("img", { class: "preview-image", alt: "", draggable: "false" });
  const busy = spinner();
  const stage = h("div", { class: "preview-stage" }, image, busy);
  const title = h("div", { class: "preview-title" });
  const meta = h("div", { class: "preview-meta" });
  const top = h("div", { class: "preview-top" },
    iconButton("back", "返回", () => close(), { class: "icon-button night" }), h("div", { class: "preview-text" }, title, meta));
  const fit = iconButton("fit", "适应屏幕", () => setFit(), { class: "icon-button night" });
  const zoomOut = iconButton("minus", "缩小", () => zoomBy(1 / ZOOM_STEP), { class: "icon-button night" });
  const percent = h("span", { class: "zoom-percent", text: "—" });
  const zoomIn = iconButton("plus", "放大", () => zoomBy(ZOOM_STEP), { class: "icon-button night" });
  const previous = iconButton("left", "上一张", () => go(-1), { class: "icon-button night" });
  const counter = h("span", { class: "preview-counter" });
  const flip = h("button", { class: "button night", type: "button", onclick: () => toggleBack() });
  const next = iconButton("right", "下一张", () => go(1), { class: "icon-button night" });
  const bottom = h("div", { class: "preview-bottom" },
    h("div", { class: "zoom-bar" }, fit, zoomOut, percent, zoomIn),
    h("div", { class: "nav-row" }, previous, h("span", { class: "grow" }), counter, flip, h("span", { class: "grow" }), next));
  const el = h("div", { class: "preview", role: "dialog", "aria-modal": "true", "aria-label": "卡片预览" }, stage, top, bottom);

  // ---- image and zoom ----------------------------------------------------------------
  let natural = null; // { w, h } of the image shown
  let full = false; // the original (not the grid image) is shown
  let scale = 1, x = 0, y = 0, atFit = true;
  let shownKey = "";

  function area() {
    const rect = stage.getBoundingClientRect();
    const topInset = top.getBoundingClientRect().height + 8;
    const bottomInset = bottom.getBoundingClientRect().height + 8;
    const width = Math.max(rect.width - 24, 50);
    const height = Math.max(rect.height - topInset - bottomInset, 50);
    return { width, height, cx: rect.width / 2, cy: topInset + height / 2 };
  }

  const fitScale = () => {
    if (!natural) return 1;
    const { width, height } = area();
    return Math.min(width / natural.w, height / natural.h);
  };
  const maxScale = () => Math.max(fitScale() * 4, 2);

  function clamp() {
    const { width, height } = area();
    const limitX = Math.max(0, (natural.w * scale - width) / 2);
    const limitY = Math.max(0, (natural.h * scale - height) / 2);
    x = Math.min(limitX, Math.max(-limitX, x));
    y = Math.min(limitY, Math.max(-limitY, y));
  }

  function render(offsetX = 0) {
    if (!natural) return;
    const { cx, cy } = area();
    image.style.width = `${natural.w}px`;
    image.style.height = `${natural.h}px`;
    image.style.transform = `translate(${cx + x + offsetX - (natural.w * scale) / 2}px, ${cy + y - (natural.h * scale) / 2}px) scale(${scale})`;
    percent.textContent = full ? `${Math.round(scale * 100)}%` : "—";
    for (const button of [fit, zoomOut, zoomIn]) button.disabled = !full;
  }

  function setFit() {
    scale = fitScale();
    x = 0;
    y = 0;
    atFit = true;
    render();
  }

  /** Zoom to target around a point of the stage (its centre by default). */
  function zoomTo(target, px, py) {
    if (!natural || !full) return;
    const { cx, cy } = area();
    px ??= cx;
    py ??= cy;
    const next = Math.min(maxScale(), Math.max(fitScale(), target));
    const imageX = (px - (cx + x)) / scale;
    const imageY = (py - (cy + y)) / scale;
    x = px - cx - imageX * next;
    y = py - cy - imageY * next;
    scale = next;
    atFit = Math.abs(scale - fitScale()) < 1e-6;
    clamp();
    render();
  }

  const zoomBy = (factor, px, py) => zoomTo(scale * factor, px, py);

  function show(item) {
    const back = showBack && !!item.backUri;
    const key = `${item.id}:${back}`;
    if (key === shownKey) return;
    shownKey = key;
    const tile = el.ownerDocument.querySelector(`.card-tile[data-key="${CSS.escape(String(item.id))}"] img`);
    const placeholder = back ? item.backMediumUri ?? item.backSmallUri : tile?.currentSrc || item.mediumUri || item.smallUri;
    const original = back ? item.backUri ?? item.backMediumUri : item.uri ?? item.mediumUri;
    full = false;
    natural = null;
    busy.hidden = false;
    image.alt = item.title;
    image.style.visibility = "hidden";
    const reveal = (source, isFull) => {
      if (shownKey !== key) return;
      natural = { w: source.naturalWidth || 1, h: source.naturalHeight || 1 };
      full = isFull;
      image.src = source.src;
      image.style.visibility = "visible";
      if (isFull) busy.hidden = true;
      setFit();
    };
    if (placeholder && placeholder !== original) {
      const early = new Image();
      early.onload = () => {
        if (!full) reveal(early, false);
      };
      early.src = placeholder;
    }
    const loader = new Image();
    loader.decoding = "async";
    loader.onload = () => reveal(loader, true);
    loader.onerror = () => {
      if (shownKey === key) busy.hidden = true;
    };
    loader.src = original;
  }

  // ---- paging --------------------------------------------------------------------------
  const items = () => visibleItems(packId);
  const index = () => items().findIndex((item) => String(item.id) === String(currentId));

  function go(delta) {
    const list = items();
    const position = index();
    const target = position + delta;
    if (target >= 0 && target < list.length) {
      currentId = list[target].id;
      onItem(currentId);
      update();
    } else if (delta > 0) {
      const collection = findPack(artistKey, packId);
      const detail = detailState(packId);
      if (collection && !detail.complete && !detail.loading) requestNextPage(collection);
    }
  }

  function toggleBack() {
    showBack = !showBack;
    update();
  }

  // ---- gestures ------------------------------------------------------------------------
  const pointers = new Map();
  let gesture = null;
  let lastTap = 0;

  stage.addEventListener("wheel", (event) => {
    event.preventDefault();
    const rect = stage.getBoundingClientRect();
    zoomBy(Math.exp(-event.deltaY * (event.deltaMode === 1 ? 0.05 : 0.002)), event.clientX - rect.left, event.clientY - rect.top);
  }, { passive: false });

  stage.addEventListener("pointerdown", (event) => {
    try {
      stage.setPointerCapture(event.pointerId);
    } catch {
      // A pointer that is already gone; the gesture still works without capture.
    }
    const rect = stage.getBoundingClientRect();
    pointers.set(event.pointerId, { x: event.clientX - rect.left, y: event.clientY - rect.top });
    startGesture();
  });

  function startGesture() {
    const points = [...pointers.values()];
    if (points.length === 1) {
      gesture = { kind: "drag", start: points[0], x, y, moved: false, time: performance.now() };
    } else if (points.length === 2) {
      const [a, b] = points;
      gesture = { kind: "pinch", distance: Math.hypot(a.x - b.x, a.y - b.y) || 1, mid: { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 }, scale, x, y };
    }
  }

  stage.addEventListener("pointermove", (event) => {
    if (!pointers.has(event.pointerId) || !gesture || !natural) return;
    const rect = stage.getBoundingClientRect();
    pointers.set(event.pointerId, { x: event.clientX - rect.left, y: event.clientY - rect.top });
    const points = [...pointers.values()];
    if (gesture.kind === "drag" && points.length === 1) {
      const dx = points[0].x - gesture.start.x;
      const dy = points[0].y - gesture.start.y;
      if (Math.hypot(dx, dy) > 6) gesture.moved = true;
      if (!atFit) {
        x = gesture.x + dx;
        y = gesture.y + dy;
        clamp();
        render();
      } else {
        render(dx); // swipe feedback
      }
    } else if (gesture.kind === "pinch" && points.length === 2 && full) {
      const [a, b] = points;
      const distance = Math.hypot(a.x - b.x, a.y - b.y);
      const mid = { x: (a.x + b.x) / 2, y: (a.y + b.y) / 2 };
      const { cx, cy } = area();
      const target = Math.min(maxScale(), Math.max(fitScale(), gesture.scale * (distance / gesture.distance)));
      const imageX = (gesture.mid.x - (cx + gesture.x)) / gesture.scale;
      const imageY = (gesture.mid.y - (cy + gesture.y)) / gesture.scale;
      scale = target;
      x = mid.x - cx - imageX * target;
      y = mid.y - cy - imageY * target;
      atFit = Math.abs(scale - fitScale()) < 1e-6;
      clamp();
      render();
    }
  });

  const endPointer = (event) => {
    if (!pointers.has(event.pointerId)) return;
    const rect = stage.getBoundingClientRect();
    const point = { x: event.clientX - rect.left, y: event.clientY - rect.top };
    pointers.delete(event.pointerId);
    if (gesture?.kind === "drag" && pointers.size === 0) {
      const dx = point.x - gesture.start.x;
      if (atFit && gesture.moved && Math.abs(dx) > 60) {
        go(dx < 0 ? 1 : -1);
      } else if (!gesture.moved) {
        const now = performance.now();
        if (now - lastTap < 320) {
          lastTap = 0;
          if (atFit) zoomTo(Math.max(fitScale() * 2.5, 1), point.x, point.y);
          else setFit();
          return;
        }
        lastTap = now;
      }
      render();
    }
    gesture = null;
    if (pointers.size) startGesture();
  };
  stage.addEventListener("pointerup", endPointer);
  stage.addEventListener("pointercancel", endPointer);

  const onKey = (event) => {
    if (event.altKey || event.ctrlKey || event.metaKey) return;
    if (event.key === "Escape") close();
    else if (event.key === "ArrowLeft") go(-1);
    else if (event.key === "ArrowRight") go(1);
    else if (event.key === "+" || event.key === "=") zoomBy(ZOOM_STEP);
    else if (event.key === "-") zoomBy(1 / ZOOM_STEP);
    else if (event.key === "0") setFit();
    else if (event.key === "b" || event.key === "B") toggleBack();
    else return;
    event.preventDefault();
  };
  window.addEventListener("keydown", onKey);
  const onResize = () => {
    if (!natural) return;
    if (atFit) setFit();
    else {
      scale = Math.min(maxScale(), Math.max(fitScale(), scale));
      clamp();
      render();
    }
  };
  window.addEventListener("resize", onResize);

  // ---- state ---------------------------------------------------------------------------
  function update() {
    const collection = findPack(artistKey, packId);
    const list = packList(artistKey);
    if (!collection && findArtist(artistKey) && !list.packs && !list.loading && !list.error) requestPacks(artistKey);
    const detail = detailState(packId);
    const all = items();
    let position = index();
    // A card further down the pack (opened from a link): keep reading pages until it appears.
    if (position < 0 && collection && !detail.complete && !detail.loading && !detail.error) requestNextPage(collection);
    if (position < 0 && all.length && (detail.complete || detail.error)) {
      currentId = all[0].id;
      onItem(currentId);
      position = 0;
    }
    if (position >= all.length - 2 && collection && !detail.complete && !detail.loading && !detail.error && all.length) {
      requestNextPage(collection);
    }
    const item = all[position];
    const back = showBack && !!item?.backUri;
    title.textContent = item?.title ?? "";
    meta.textContent = [item?.rarity, KIND_LABELS[item?.kind], back ? "背面" : null].filter(Boolean).join(" · ");
    const filter = filterOf(packId);
    const total = filter.kind || filter.rarity ? all.length : detail.header?.collection.itemCount ?? all.length;
    counter.textContent = item ? `${position + 1} / ${total}` : "";
    flip.textContent = back ? "查看正面" : "查看背面";
    flip.disabled = !item?.backUri;
    previous.disabled = position <= 0;
    next.disabled = !(position + 1 < all.length || (!detail.complete && !detail.loading));
    if (item) {
      show(item);
      for (const neighbour of [all[position - 1], all[position + 1]]) {
        if (neighbour?.mediumUri) new Image().src = neighbour.mediumUri;
      }
    } else {
      busy.hidden = false;
    }
  }

  function destroy() {
    window.removeEventListener("keydown", onKey);
    window.removeEventListener("resize", onResize);
  }

  return { el, update, destroy };
}
