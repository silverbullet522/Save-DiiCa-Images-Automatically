import { RATE, renderCue } from "./sound-design.js";

// In draw-open the card crosses 90° between 24% and 75% of its 640 ms turn,
// about 256 ms after --turn with the gallery's easing curve.
const FACE_UP = 256;
const CHARGE = 410;
const priority = ["limited", "ur", "sr", "r", "n"];

function highlight(results) {
  const names = results.map(({ code }) => code.toLowerCase());
  const best = priority.find((name) => names.includes(name));
  return { names, best, index: names.indexOf(best), major: best === "ur" || best === "limited" };
}

/** A hand has a single dramatic beat, on the first card that triggers the visual spotlight. */
export function cueSheet(results, firstTurn, stagger, completeAt = null) {
  if (!results.length) return [];
  const { names, best, index, major } = highlight(results);
  const at = (i) => firstTurn + i * stagger + FACE_UP;
  const peak = at(index);
  const cues = [{ name: "deal", time: 0, gain: .75 }];
  if (major) cues.push({ name: "charge", time: peak - CHARGE, gain: .72 });
  names.forEach((code, i) => {
    const time = at(i);
    const distance = time - peak;
    const special = code === "limited" || code === "ur" || code === "sr";
    if (special && i === index) {
      cues.push({ name: code, time, gain: major ? .83 : .76 });
      return;
    }
    // Leave space for the rising tone, impact and its first echoes. Other rare cards
    // get a brief shimmer instead of a second overlapping fanfare.
    let gain = names.length === 1 ? .7 : special ? .45 : .55;
    if (major && distance >= -540 && distance <= 720) gain = .18;
    else if (major && distance > 720) gain = .32;
    else if (best === "sr" && Math.abs(distance) <= 320) gain = .28;
    cues.push({ name: special ? "spark" : code, time, gain });
  });
  if (completeAt != null) {
    // The fanfare must not mask a rare card in the last slot.
    cues.push({ name: "complete", time: Math.max(completeAt, peak + (major ? 1100 : 0)), gain: .78 });
  }
  return cues.sort((a, b) => a.time - b.time);
}

/** With motion already reduced, announce only the final result, without a delayed sequence. */
export function instantCues(results, complete) {
  if (complete) return [{ name: "complete", time: 0, gain: .78 }];
  if (!results.length) return [];
  const { best, major } = highlight(results);
  return [{ name: best, time: 0, gain: major ? .83 : .7 }];
}

// Reuse a single context across packs. Synthesize only cues used in this hand.
const engines = new WeakMap();
export function drawSound(enabled, scope = globalThis) {
  let engine, output;
  let generation = 0;
  const playing = new Map();

  // Must run directly in the pointer or keyboard handler, before awaiting storage.
  function unlock() {
    if (!enabled()) return;
    try {
      const Audio = scope.AudioContext ?? scope.webkitAudioContext;
      if (!Audio) return;
      if (!engines.has(Audio)) engines.set(Audio, { context: new Audio(), buffers: new Map() });
      engine = engines.get(Audio);
      const { context } = engine;
      if (context.state !== "running") context.resume().catch(() => {});
      if (!output) {
        output = context.createDynamicsCompressor();
        output.threshold.value = -2.5;
        output.knee.value = 5;
        output.ratio.value = 6;
        if (output.attack) output.attack.value = .002;
        if (output.release) output.release.value = .12;
        output.connect(context.destination);
      }
    } catch { /* Audio is optional on devices with restricted playback. */ }
  }

  function stop() {
    generation++;
    for (const [voice, { volume, start }] of playing) {
      const now = engine.context.currentTime;
      // Cancel future hits outright. Fade active bass tails for a few milliseconds to avoid a click.
      if (start < now && volume.gain.linearRampToValueAtTime) {
        volume.gain.setValueAtTime(volume.gain.value, now);
        volume.gain.linearRampToValueAtTime(0, now + .012);
        voice.stop(now + .014);
      } else voice.stop();
    }
    playing.clear();
  }

  function* schedule(sheet) {
    const { context, buffers } = engine;
    const origin = context.currentTime;
    const latency = Math.min(.12, (context.baseLatency ?? 0) + (context.outputLatency ?? 0));
    for (const { name, time = 0, gain = .7 } of sheet) {
      if (!buffers.has(name)) {
        const samples = yield* renderCue(name);
        const buffer = context.createBuffer(1, samples.length, RATE);
        buffer.getChannelData(0).set(samples);
        buffers.set(name, buffer);
      }
      const at = origin + time / 1000 - latency;
      if (time && context.currentTime > at + .25) continue;
      const voice = context.createBufferSource();
      const volume = context.createGain();
      volume.gain.value = gain;
      voice.buffer = buffers.get(name);
      voice.connect(volume).connect(output);
      voice.onended = () => playing.delete(voice);
      const start = Math.max(at, context.currentTime);
      voice.start(start);
      playing.set(voice, { volume, start });
    }
  }

  function play(sheet) {
    if (!enabled() || !engine || !output) return;
    const current = generation;
    const work = schedule(sheet);
    function run() {
      if (generation !== current || !enabled() || scope.document.hidden) return;
      const end = performance.now() + 3;
      try {
        do {
          if (work.next().done) return;
        } while (performance.now() < end);
        if (scope.scheduler?.yield) scope.scheduler.yield().then(run, () => {});
        else setTimeout(run, 0);
      } catch { /* A suspended or unavailable output never blocks the draw. */ }
    }
    run();
  }

  function onVisibility() {
    if (scope.document.hidden) stop();
  }
  scope.document.addEventListener("visibilitychange", onVisibility);
  scope.addEventListener?.("pagehide", stop);
  return {
    unlock, stop, play,
    destroy() {
      stop();
      output?.disconnect();
      scope.document.removeEventListener("visibilitychange", onVisibility);
      scope.removeEventListener?.("pagehide", stop);
    },
  };
}
