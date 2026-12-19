// The same D-major score as tools/generate_draw_sounds.py, rendered directly into Web Audio buffers.
const RATE = 24000;
const TAU = Math.PI * 2;
const HEADROOM = 10 ** (-1.5 / 20);
const [D3, A3, D4, E4, FS4, A4, B4, D5, E5, FS5, A5, B5, D6, FS6] =
  [50, 57, 62, 64, 66, 69, 71, 74, 76, 78, 81, 83, 86, 90];

// Duration in ms, peak amplitude and the list of [onset in ms, MIDI pitch, strength].
const score = {
  deal: [250, .205, [[12, D4, .32], [67, A4, .17]]],
  n: [170, .172, [[0, D5, 1]]],
  r: [260, .198, [[0, FS5, .92], [49, A5, .59]]],
  sr: [430, .225, [[0, A4, .82], [41, D5, .90], [87, B5, .50]]],
  ur: [700, .254, [[0, D5, .92], [48, FS5, .73], [101, A5, .58], [169, D6, .45], [277, A5, .20]]],
  limited: [1080, .285, [[0, A4, .96], [38, D5, .82], [82, FS5, .65], [130, A5, .60], [187, B5, .45],
    [250, D6, .48], [326, FS6, .29], [408, D6, .22], [526, A5, .16]]],
  complete: [1500, .34, [[0, E5, .82], [96, A5, .65], [204, B5, .62], [360, D5, 1], [377, FS5, .74],
    [395, A5, .58], [432, D6, .58], [620, FS6, .23], [754, D6, .23]]],
};

const frames = (ms) => ms * RATE / 1000;
const angularFrequency = (note) => TAU * 440 * 2 ** ((note - 69) / 12);

// Seed a separate xorshift stream per cue. Paper noise can never consume a card draw.
function noise(name) {
  let value = 2166136261;
  for (const c of name) value = Math.imul(value ^ c.charCodeAt(0), 16777619);
  return () => {
    value ^= value << 13;
    value ^= value >>> 17;
    value ^= value << 5;
    return value / 2147483648;
  };
}

function brush(out, start, duration, strength, random) {
  const offset = frames(start);
  const count = frames(duration);
  let low = 0, high = 0;
  for (let i = 0; i < count; i++) {
    const position = i / count;
    low += (.15 + .39 * position) * (random() - low);
    high += .078 * (low - high);
    const tap = .29 * Math.sin(TAU * (237 - 115 * position) * i / RATE);
    out[offset + i] += strength * Math.sin(Math.PI * position) ** 2 * (low - high + tap);
  }
}

// Yield in small blocks so rendering a new high-rarity cue can share frames with the animation.
function* chime(out, start, note, strength, decay) {
  const offset = frames(start);
  const pitch = angularFrequency(note);
  for (let i = offset; i < out.length; i++) {
    const t = (i - offset) / RATE;
    const phase = pitch * t + .04 * (1 - Math.exp(-140 * t));
    const tail = Math.exp(-t / decay);
    const tone = Math.sin(phase) + .24 * Math.sin(phase * .5) + .13 * tail * Math.sin(phase * 2.01);
    const bell = .085 * Math.sin(phase * 2.76) + .049 * Math.sin(phase * 4.13);
    out[i] += strength * Math.min(1, t / .0035) * tail * (tone + bell * Math.exp(-42 * t));
    if ((i + 1) % 2048 === 0) yield;
  }
}

function* strings(out, start, chord, strength) {
  const offset = frames(start);
  for (const [j, note] of chord.entries()) {
    const pitch = angularFrequency(note);
    for (let i = offset; i < out.length; i++) {
      const t = (i - offset) / RATE;
      const phase = pitch * t + .04 * Math.sin(TAU * 5.3 * t + j);
      const envelope = (1 - Math.exp(-28 * t)) * Math.exp(-3.7 * t);
      out[i] += strength * envelope * (
        Math.sin(phase) + .48 * Math.sin(phase * 1.005) + .15 * Math.sin(phase * 2.001));
      if ((i + 1) % 2048 === 0) yield;
    }
  }
}

export function* renderCue(name) {
  const [duration, peak, notes] = score[name];
  const samples = new Float32Array(frames(duration));
  const random = noise(name);
  if (name === "deal") {
    brush(samples, 0, 138, .97, random);
    brush(samples, 46, 114, .63, random);
    brush(samples, 96, 103, .44, random);
  } else brush(samples, 0, 31, .26, random);
  yield;
  for (const [start, note, strength] of notes) {
    yield* chime(samples, start, note, strength, Math.min(.222, duration / 4040));
  }
  if (name === "sr") yield* strings(samples, 0, [D4, FS4], .102);
  else if (name === "ur" || name === "limited") {
    yield* strings(samples, 0, [D3, A3, FS4, B4], .17);
    brush(samples, 31, 210, .095, random);
    if (name === "limited") yield* strings(samples, 228, [D4, E4, A4], .088);
  } else if (name === "complete") {
    yield* strings(samples, 0, [A3, E4, B4], .12);
    yield* strings(samples, 349, [D3, A3, D4, FS4], .215);
    brush(samples, 200, 261, .12, random);
  }
  if (duration >= 260) {
    for (const [ms, gain] of [[29, .11], [53, .075], [83, .047]]) {
      const lag = frames(ms);
      for (let i = lag; i < samples.length; i++) samples[i] += samples[i - lag] * gain;
      yield;
    }
  }
  const fade = Math.min(Math.floor(samples.length / 3), RATE / 8);
  for (let i = 0; i < fade; i++) samples[samples.length - 1 - i] *= .5 - .5 * Math.cos(Math.PI * i / fade);
  let max = 0;
  for (let i = 0; i < samples.length; i++) max = Math.max(max, Math.abs(samples[i]));
  const scale = peak * HEADROOM / max;
  for (let i = 0; i < samples.length; i++) samples[i] *= scale;
  return samples;
}

export function cueSheet(results, firstTurn, stagger) {
  const many = results.length > 1;
  return [{ name: "deal", time: 0, gain: .68 },
    ...results.map(({ code }, index) => ({
      name: code.toLowerCase(), time: firstTurn + index * stagger + 200,
      gain: many ? .31 : .7,
    }))];
}

// Reuse a single context across packs. Each of the seven short buffers is created on first use.
const engines = new WeakMap();
export function drawSound(enabled, scope = globalThis) {
  let engine, output;
  let generation = 0;
  const playing = new Set();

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
        output.threshold.value = -6;
        output.knee.value = 4;
        output.ratio.value = 8;
        output.connect(context.destination);
      }
    } catch { /* Audio is optional on devices with restricted playback. */ }
  }

  function stop() {
    generation++;
    for (const voice of playing) voice.stop();
    playing.clear();
  }

  function* schedule(sheet) {
    const { context, buffers } = engine;
    const origin = context.currentTime;
    for (const { name, time = 0, gain = .7 } of sheet) {
      if (!buffers.has(name)) {
        const samples = yield* renderCue(name);
        const buffer = context.createBuffer(1, samples.length, RATE);
        buffer.getChannelData(0).set(samples);
        buffers.set(name, buffer);
      }
      const at = origin + time / 1000;
      if (time && context.currentTime > at + .25) continue;
      const voice = context.createBufferSource();
      const volume = context.createGain();
      volume.gain.value = gain;
      voice.buffer = buffers.get(name);
      voice.connect(volume).connect(output);
      voice.onended = () => playing.delete(voice);
      voice.start(Math.max(at, context.currentTime));
      playing.add(voice);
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
        setTimeout(run, 0);
      } catch { /* A suspended or unavailable output never blocks the draw. */ }
    }
    run();
  }

  function onVisibility() {
    if (scope.document.hidden) stop();
  }
  scope.document.addEventListener("visibilitychange", onVisibility);
  return {
    unlock, stop, play,
    destroy() {
      stop();
      output?.disconnect();
      scope.document.removeEventListener("visibilitychange", onVisibility);
    },
  };
}
