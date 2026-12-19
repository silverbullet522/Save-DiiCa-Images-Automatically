// 预览: one card at full size over the pack, with zoom, paging and the card back.
import { KIND_LABELS } from "../catalog.js";
import { h, icon, iconButton, spinner } from "../dom.js";
import {
  artist as findArtist, detailState, filterOf, pack as findPack, packList, requestNextPage, requestPacks, state, visibleItems,
} from "../state.js";

const ZOOM_STEP = 1.25;

/** Fit and pan use the axes on screen. Odd quarter turns swap the original dimensions. */
export function previewMetrics(image, turns, viewport, scale = 1) {
  const w = turns % 2 ? image.h : image.w;
  const h = turns % 2 ? image.w : image.h;
  return {
    fit: Math.min(viewport.width / w, viewport.height / h),
    limitX: Math.max(0, (w * scale - viewport.width) / 2),
    limitY: Math.max(0, (h * scale - viewport.height) / 2),
  };
}

export function previewView({ artistKey, packId, itemId, close, onItem }) {
  let currentId = itemId;
  let showBack = false;

  const image = h("img", { class: "preview-image", alt: "", draggable: "false" });
  // A tiny downsample of the already loaded image supplies the ambient colors.
  // Display it without reading any pixels, so cross-origin thumbnails also work.
  const ambient = h("canvas", { class: "preview-glow", width: 24, height: 24, "aria-hidden": "true" });
  const glow = ambient.getContext("2d");
  const busy = spinner();
  const unavailable = h("p", { class: "preview-unavailable", role: "status", text: "暂时无法预览，请返回卡包查看。", hidden: true });
  const stage = h("div", { class: "preview-stage" }, image, busy, unavailable);
  const title = h("div", { class: "preview-title" });
  const meta = h("div", { class: "preview-meta" });
  const retry = h("button", { class: "button night", type: "button", hidden: true, onclick: () => {
    const item = items()[index()];
    if (item) show(item, true);
    update();
  } }, icon("refresh"), "重试");
  const rotateButton = iconButton("rotate", "顺时针旋转 90°", rotate, {
    class: "icon-button night", title: "顺时针旋转 90°（R）", "aria-keyshortcuts": "R", disabled: true,
  });
  const top = h("div", { class: "preview-top" },
    iconButton("back", "返回", () => close(), { class: "icon-button night" }),
    h("div", { class: "preview-text" }, title, meta), retry, rotateButton);
  const fit = iconButton("fit", "适应屏幕", () => setFit(), { class: "icon-button night" });
  const zoomOut = iconButton("minus", "缩小", () => zoomBy(1 / ZOOM_STEP), { class: "icon-button night" });
  const percent = h("span", { class: "zoom-percent", text: "—" });
  const zoomIn = iconButton("plus", "放大", () => zoomBy(ZOOM_STEP), { class: "icon-button night" });
  const previous = iconButton("left", "上一张", () => go(-1), { class: "icon-button night" });
  const counter = h("span", { class: "preview-counter" });
  const flipText = h("span");
  const flip = h("button", { class: "button night", type: "button", onclick: () => toggleBack() }, icon("flip"), flipText);
  const next = iconButton("right", "下一张", () => go(1), { class: "icon-button night" });
  const bottom = h("div", { class: "preview-bottom" },
    h("div", { class: "zoom-bar" }, fit, zoomOut, percent, zoomIn),
    h("div", { class: "nav-row" }, previous, h("span", { class: "grow" }), counter, flip, h("span", { class: "grow" }), next));
  const el = h("div", { class: "preview", role: "dialog", "aria-modal": "true", "aria-label": "卡片预览" }, ambient, stage, top, bottom);

  // ---- image and zoom ----------------------------------------------------------------
  let natural = null; // { w, h } of the image shown
  let full = false; // the original (not the grid image) is shown
  let scale = 1, x = 0, y = 0, atFit = true;
  let turns = 0;
  let shownKey = "";
  let imageRequest = 0;

  function area() {
    const rect = stage.getBoundingClientRect();
    const topInset = top.getBoundingClientRect().height + 8;
    const bottomInset = bottom.getBoundingClientRect().height + 8;
    const width = Math.max(rect.width - 24, 50);
    const height = Math.max(rect.height - topInset - bottomInset, 50);
    return { width, height, cx: rect.width / 2, cy: topInset + height / 2 };
  }

  const fitScale = () => natural ? previewMetrics(natural, turns, area()).fit : 1;
  const maxScale = () => Math.max(fitScale() * 4, 2);

  function clamp() {
    const { limitX, limitY } = previewMetrics(natural, turns, area(), scale);
    x = Math.min(limitX, Math.max(-limitX, x));
    y = Math.min(limitY, Math.max(-limitY, y));
  }

  function render(offsetX = 0) {
    if (!natural) return;
    const { cx, cy } = area();
    image.style.width = `${natural.w}px`;
    image.style.height = `${natural.h}px`;
    // Center the original around its origin first, then rotate it. Gestures stay in screen coordinates.
    image.style.transform = `translate(${cx + x + offsetX}px, ${cy + y}px) rotate(${turns * 90}deg) scale(${scale}) translate(-50%, -50%)`;
    percent.textContent = full ? `${Math.round(scale * 100)}%` : "—";
    fit.disabled = zoomOut.disabled = !full || atFit;
    zoomIn.disabled = !full || scale >= maxScale();
  }

  function setFit() {
    scale = fitScale();
    x = 0;
    y = 0;
    atFit = true;
    render();
  }

  function rotate() {
    if (!natural) return;
    turns = (turns + 1) % 4;
    resetGestures();
    setFit();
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

  function show(item, forceReload = false) {
    const back = showBack && !!item.backUri;
    const key = `${item.id}:${back}`;
    if (key === shownKey && !forceReload) return;
    if (key !== shownKey) turns = 0;
    resetGestures();
    shownKey = key;
    const request = ++imageRequest;
    const tile = el.ownerDocument.querySelector(`.card-tile[data-key="${CSS.escape(String(item.id))}"] img`);
    const placeholder = back ? item.backMediumUri ?? item.backSmallUri : tile?.currentSrc || item.mediumUri || item.smallUri;
    const original = (back ? item.backUri : item.uri) ?? placeholder;
    full = false;
    natural = null;
    percent.textContent = "—";
    rotateButton.disabled = fit.disabled = zoomOut.disabled = zoomIn.disabled = true;
    retry.hidden = true;
    busy.hidden = false;
    glow?.clearRect(0, 0, ambient.width, ambient.height);
    image.alt = item.title;
    image.style.visibility = "hidden";
    const reveal = (source, isFull) => {
      if (imageRequest !== request) return;
      natural = { w: source.naturalWidth || 1, h: source.naturalHeight || 1 };
      full = isFull;
      image.src = source.src;
      image.style.visibility = "visible";
      glow?.drawImage(source, 0, 0, ambient.width, ambient.height);
      rotateButton.disabled = false;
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
      if (imageRequest !== request) return;
      busy.hidden = false;
      retry.hidden = false;
      meta.textContent = "原图加载失败";
      if (natural) setFit();
    };
    if (original) loader.src = original;
    else loader.onerror();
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
    if (flip.disabled) return;
    showBack = !showBack;
    update();
  }

  // ---- gestures ------------------------------------------------------------------------
  const pointers = new Map();
  let gesture = null;
  let lastTap = 0;

  function resetGestures() {
    pointers.clear();
    gesture = null;
    lastTap = 0;
  }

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
    else if (event.key === "r" || event.key === "R") {
      if (!event.repeat) rotate();
    }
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
    const filter = filterOf(packId);
    const total = filter.kind || filter.rarity ? all.length : detail.header?.collection.itemCount ?? all.length;
    counter.textContent = item ? `${position + 1} / ${total}` : "";
    flipText.textContent = back ? "查看正面" : "查看背面";
    flip.disabled = !item?.backUri;
    previous.disabled = position <= 0;
    next.disabled = !item || !(position + 1 < all.length || (!detail.complete && !detail.loading));
    if (item) {
      unavailable.hidden = true;
      show(item);
      if (retry.hidden) meta.textContent = [item.rarity, KIND_LABELS[item.kind], back ? "背面" : null].filter(Boolean).join(" · ");
      for (const neighbour of [all[position - 1], all[position + 1]]) {
        if (neighbour?.mediumUri) new Image().src = neighbour.mediumUri;
      }
    } else {
      fit.disabled = zoomOut.disabled = zoomIn.disabled = true;
      const missing = !collection && !state.catalogLoading && (!!list.packs || !findArtist(artistKey));
      busy.hidden = !!(missing || list.error || detail.complete || detail.error);
      unavailable.hidden = !busy.hidden;
    }
  }

  function destroy() {
    imageRequest++;
    window.removeEventListener("keydown", onKey);
    window.removeEventListener("resize", onResize);
  }

  return { el, update, destroy };
}
