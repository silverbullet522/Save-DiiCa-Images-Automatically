// Transient effects only. Layout, selection, the current preview and its zoom never depend on animation.
const reduced = globalThis.matchMedia?.("(prefers-reduced-motion: reduce)");
const easeOut = "cubic-bezier(.2,.8,.22,1)";

export function animate(element, frames, timing) {
  if (!element?.animate || reduced?.matches) return null;
  return element.animate(frames, { easing: easeOut, ...timing });
}

const clamp = (value, min, max) => Math.max(min, Math.min(max, value));

/** The same face may receive a higher-resolution image or a retry. Neither should replay an effect. */
export function previewChange(previous, next) {
  if (!previous) return "enter";
  if (previous.id !== next.id) return next.index > previous.index ? "next" : "previous";
  if (previous.back !== next.back) return next.back ? "toBack" : "toFront";
  return null;
}

/** Outgoing and incoming faces use the same perspective and timing, exactly half a turn apart. */
export function previewFrames(change, area, tile, size) {
  const depth = Math.max(1250, area.width * 2.4);
  if (change === "toBack" || change === "toFront") {
    const sign = change === "toBack" ? 1 : -1;
    // Compensate for the near edge growing in perspective and the small roll of the sheet.
    // Both sides share this curve even when a rotated landscape front turns into a portrait back.
    const aspect = Math.max(area.width / area.height, area.height / area.width);
    const allowance = area.width / (2 * depth) + .016 * aspect + .026;
    const face = (initial) => Array.from({ length: 9 }, (_, index) => {
      const progress = index / 8;
      const lift = index === 8 ? 0 : Math.sin(progress * Math.PI);
      const scale = 1 / (1 + allowance * lift);
      const angle = sign * (initial - progress * 180);
      return {
        transform: `perspective(${depth}px) rotateZ(${-.85 * sign * lift}deg) rotateY(${angle}deg) scale(${scale})`,
      };
    });
    return {
      incoming: face(180), outgoing: face(0), duration: 515, easing: "cubic-bezier(.38,.03,.26,1)", shine: true,
    };
  }
  if (change === "next" || change === "previous") {
    const direction = change === "next" ? 1 : -1;
    const distance = Math.min(area.width * .54, 440);
    const scale = 1 / (1.08 + .055 * area.width / area.height);
    const offset = (amount) => ({
      transform: `perspective(${depth}px) translateX(${distance * amount}px) rotateY(${-16 * amount}deg) rotateZ(${3 * amount}deg) scale(${amount ? scale : 1})`,
      opacity: amount ? 0 : 1,
    });
    return {
      incoming: [offset(direction), offset(0)], outgoing: [offset(0), offset(-direction)],
      duration: 355, easing: "cubic-bezier(.19,.77,.25,1)",
    };
  }
  if (change !== "enter") return null;
  // A directly linked or off-screen card has no visible tile to lift it from.
  const local = tile?.width && tile?.height && tile.bottom > 0 && tile.top < area.cy + area.height / 2;
  const x = local ? tile.left + tile.width / 2 - area.cx : 0;
  const y = local ? tile.top + tile.height / 2 - area.cy : 26;
  const scale = local ? clamp(Math.min(tile.width / size.width, tile.height / size.height), .1, 1) : .9;
  return {
    incoming: [
      { transform: `translate(${x}px, ${y}px) scale(${scale}) rotate(-2deg)`, opacity: .28 },
      { transform: "translate(0, 0) scale(1) rotate(0deg)", opacity: 1 },
    ],
    duration: 390, easing: "cubic-bezier(.16,.8,.2,1)",
  };
}

/** Reverse the change in the viewport. The fitted image underneath is already at the final pose. */
export function cameraFrames(before, after, turn = null) {
  const scale = before.scale / after.scale;
  const x = before.x - after.x * scale;
  const y = before.y - after.y * scale;
  const frame = (dx, dy, angle, factor) => ({
    transform: `translate(${dx}px, ${dy}px) rotate(${angle}deg) scale(${factor})`,
  });
  const start = frame(x, y, turn ? -90 : 0, scale);
  const end = frame(0, 0, 0, 1);
  if (!turn) return { incoming: [start, end], duration: 175, easing: easeOut };

  // During a quarter turn the diagonal can be larger than either endpoint. Fit the rotated
  // bounding box at 5° intervals, with a small safety margin for interpolation in between.
  const { area, width, height } = turn;
  const incoming = Array.from({ length: 19 }, (_, index) => {
    const angle = 90 - index * 5;
    const cos = Math.cos(angle * Math.PI / 180);
    const sin = Math.sin(angle * Math.PI / 180);
    const fit = Math.min(area.width / (width * cos + height * sin), area.height / (width * sin + height * cos));
    return frame(0, 0, -angle, fit * (1 - .035 * Math.sqrt(sin * cos)));
  });
  // A magnified card first eases back into the viewport before turning.
  if (x || y || scale > Math.min(area.width / height, area.height / width) + .001) incoming.unshift(start);
  else incoming[0] = start;
  incoming[incoming.length - 1] = end;
  return { incoming, duration: 410, easing: "cubic-bezier(.33,.03,.23,1)" };
}

/** Return an idempotent cleanup hook so a gesture or rapid navigation can settle a turn immediately. */
export function transitionFaces(current, previous, frames, onSettled) {
  const retire = () => previous?.el.remove();
  if (!frames) {
    retire();
    return null;
  }
  const { duration, easing } = frames;
  const timing = { duration, easing, fill: "both" };
  const incoming = animate(current.el, frames.incoming, timing);
  if (!incoming) {
    retire();
    return null;
  }
  const outgoing = previous && animate(previous.el, frames.outgoing, timing);
  const foil = frames.shine ? animate(current.foil, [
    { transform: "translateX(-86%)", opacity: 0 },
    { transform: "translateX(-65%)", opacity: 0, offset: .37 },
    { transform: "translateX(0%)", opacity: .63, offset: .65 },
    { transform: "translateX(90%)", opacity: 0 },
  ], { duration, easing: "linear" }) : null;
  let finished = false;
  const finish = () => {
    if (finished) return;
    finished = true;
    retire();
    incoming.onfinish = null;
    reduced?.removeEventListener?.("change", finish);
    incoming.cancel();
    outgoing?.cancel();
    foil?.cancel();
    onSettled?.();
  };
  incoming.onfinish = finish;
  reduced?.addEventListener?.("change", finish);
  return finish;
}

/** The edge under the pointer dips away. Limit tilt and the glare at the corners. */
export function cardLight(rect, x, y) {
  const u = clamp((x - rect.left) / Math.max(1, rect.width), 0, 1);
  const v = clamp((y - rect.top) / Math.max(1, rect.height), 0, 1);
  const degrees = clamp(1100 / Math.max(1, rect.width, rect.height), 2, 5);
  return {
    pitch: (1 - 2 * v) * degrees,
    yaw: (2 * u - 1) * degrees,
    lightX: 90 * u + 5,
    lightY: 90 * v + 5,
  };
}

/** One observer for the grid. Reveal once, including cards from later pages, without animating progress updates. */
export function galleryMotion(view, grid) {
  const seen = new WeakSet();
  const visible = new IntersectionObserver((entries) => {
    let index = 0;
    for (const { target, isIntersecting } of entries) {
      if (!isIntersecting || !grid.contains(target) || seen.has(target)) continue;
      visible.unobserve(target);
      seen.add(target);
      animate(target, [
        { opacity: .15, translate: "0 18px", rotate: index % 2 ? "1.2deg" : "-1.2deg", scale: ".97" },
        { opacity: 1, translate: "0 0", rotate: "0deg", scale: "1" },
      ], { duration: 335, delay: Math.min(index++, 7) * 29, fill: "backwards" });
    }
  }, { rootMargin: "18px 0px" });
  const changes = new MutationObserver((records) => {
    for (const record of records) {
      for (const node of record.removedNodes) {
        if (node.nodeType === Node.ELEMENT_NODE) visible.unobserve(node);
      }
      for (const node of record.addedNodes) {
        if (node.nodeType === Node.ELEMENT_NODE && grid.contains(node) && !seen.has(node)) visible.observe(node);
      }
    }
  });
  changes.observe(grid, { childList: true });

  let card = null;
  let frame = 0;
  let x, y;
  function reset() {
    if (frame) cancelAnimationFrame(frame);
    frame = 0;
    card?.classList.remove("in-light");
    card = null;
  }
  function paint() {
    frame = 0;
    if (!card?.isConnected) return;
    const { pitch, yaw, lightX, lightY } = cardLight(card.getBoundingClientRect(), x, y);
    card.style.setProperty("--pitch", pitch.toFixed(2) + "deg");
    card.style.setProperty("--yaw", yaw.toFixed(2) + "deg");
    card.style.setProperty("--light-x", lightX.toFixed(1) + "%");
    card.style.setProperty("--light-y", lightY.toFixed(1) + "%");
    card.classList.add("in-light");
  }
  function track(event) {
    if (event.pointerType === "touch" || reduced?.matches) return;
    const target = event.target.closest(".card-tile, .pack-card, .detail-cover");
    if (target !== card) reset();
    if (!target) return;
    card = target;
    x = event.clientX;
    y = event.clientY;
    if (!frame) frame = requestAnimationFrame(paint);
  }
  view.addEventListener("pointermove", track, { passive: true });
  view.addEventListener("pointerleave", reset);
  view.addEventListener("pointercancel", reset);
  view.addEventListener("click", reset);
  reduced?.addEventListener?.("change", reset);
  return () => {
    reset();
    visible.disconnect();
    changes.disconnect();
    reduced?.removeEventListener?.("change", reset);
    view.removeEventListener("pointermove", track);
    view.removeEventListener("pointerleave", reset);
    view.removeEventListener("pointercancel", reset);
    view.removeEventListener("click", reset);
  };
}

/** Follow the visible portraits as the grid and the compact list exchange places. */
export function arrangeArtists(grid, compact) {
  if (grid.classList.contains("compact") === compact) return;
  const portraits = new Map();
  if (!reduced?.matches) {
    for (const avatar of grid.querySelectorAll(".avatar")) {
      const rect = avatar.getBoundingClientRect();
      if (rect.top >= window.innerHeight) break;
      if (rect.bottom > 0 && rect.width) portraits.set(avatar, rect);
    }
  }
  grid.classList.toggle("compact", compact);
  for (const [avatar, before] of portraits) {
    const after = avatar.getBoundingClientRect();
    if (!after.width || after.top >= window.innerHeight || after.bottom <= 0) continue;
    const scale = before.width / after.width;
    const dx = before.left - after.left + (before.width - after.width) / 2;
    const dy = before.top - after.top + (before.height - after.height) / 2;
    // Keep a long row from flying across unrelated portraits on desktop.
    const travel = Math.min(1, 145 / Math.max(1, Math.hypot(dx, dy)));
    animate(avatar, [
      { transform: `translate(${dx * travel}px, ${dy * travel}px) scale(${scale})`, opacity: .58 * travel },
      { transform: "none", opacity: 1 },
    ], { duration: 310 });
  }
}
