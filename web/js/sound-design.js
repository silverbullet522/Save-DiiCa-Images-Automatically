// Original draw effects. Both Web Audio and the native sample exporter use this score.
export const RATE = 24000;
const { PI, sin, cos, exp, tanh } = Math;
const TAU = 2 * PI;
const frames = ms => Math.round(ms * RATE / 1000);
const pitch = note => 440 * 2 ** ((note - 69) / 12);

// Duration in milliseconds, peak amplitude, room send. Each cue has its own dynamics.
const mix = {
  deal: [370, .34, .07], n: [122, .27, 0], r: [182, .31, .08],
  sr: [655, .48, .2], spark: [309, .33, .16], charge: [410, .49, 0],
  ur: [1580, .77, .26], limited: [2020, .83, .32], complete: [2270, .7, .3],
};
export const CUES = Object.keys(mix);

// A private noise source keeps the draw sequence independent of synthesis.
function noise(name) {
  let seed = 4791;
  for (const c of name) seed = Math.imul(seed ^ c.charCodeAt(0), 16777619);
  return () => {
    seed ^= seed << 13;
    seed ^= seed >>> 17;
    seed ^= seed << 5;
    return seed / 2147483648;
  };
}

// Yield between small blocks so that cold synthesis shares time with the animation.
function* layer(out, start, length, signal) {
  const offset = frames(start), count = Math.min(out.length - offset, frames(length));
  for (let i = 0; i < count; i++) {
    out[offset + i] += signal(i / RATE, i / count);
    if ((i & 2047) === 2047) yield;
  }
}

// Sweep the passband of a noise burst, from a short paper snap to a reverse rush of air.
function* air(out, random, at, ms, level, from, to, peak = .22) {
  let low = 0, high = 0;
  yield* layer(out, at, ms, (_, x) => {
    const cutoff = from + (to - from) * x;
    low += cutoff * (random() - low);
    high += cutoff * .25 * (low - high);
    const env = x < peak ? x / peak : (1 - x) / (1 - peak);
    return level * (low - high) * env * env;
  });
}

// A falling drum fundamental with its own short upper register for small speakers.
function* hit(out, at, body, attack, ms, level) {
  yield* layer(out, at, ms, (t, x) => {
    const phase = TAU * (body * t + attack * .022 * (1 - exp(-t / .022)));
    const ring = sin(phase) + .44 * sin(phase * 2.007) + .22 * sin(phase * 3.01);
    const snap = sin(TAU * 687 * t) * exp(-t * 240);
    return level * Math.min(1, t * 1000) * exp(-x * 5) * (tanh(ring * 1.35) + .38 * snap);
  });
}

function* flick(out, random, at, level, body) {
  yield* air(out, random, at, 50, level, .28, .89, .63);
  yield* hit(out, at + 18, body, 270, 89, .4 * level);
  yield* air(out, random, at + 20, 28, .67 * level, .98, .41, .04);
  yield* air(out, random, at + 34, 36, .36 * level, .43, .8, .11);
}

// Crystalline points of light, with the brighter partials fading first.
function* crystal(out, at, note, ms, level) {
  const hz = pitch(note);
  yield* layer(out, at, ms, (t, x) => {
    const p = TAU * hz * t;
    const tap = .23 * sin(p * 2.713) + .12 * sin(p * 3.93);
    const chime = sin(p) + .44 * sin(p * 1.0045) + .2 * sin(p * 2.001);
    return level * Math.min(1, t * 425) * exp(-5 * x) * (chime + tap * exp(-28 * t));
  });
}

// Staggered, gently detuned voices. A brighter transient gives way to a sustained chord.
function* chord(out, at, notes, ms, level) {
  for (const [j, note] of notes.entries()) {
    const hz = pitch(note), gain = level / (1 + .18 * j);
    yield* layer(out, at + j * 7, ms, (t, x) => {
      const p = TAU * hz * t + .04 * sin(TAU * 4.8 * t + j);
      const bow = sin(p) + .53 * sin(p * 1.005) + .48 * sin(p * .994);
      const edge = .54 * sin(p * 2.003) + .31 * sin(p * 3) + .17 * sin(p * 4.006);
      return gain * (1 - exp(-80 * t)) * (1 - x) ** 2 * (bow + edge * exp(-8 * t));
    });
  }
}

function* build(out, random) {
  yield* air(out, random, 0, 357, 1.03, .043, .73, .88);
  yield* air(out, random, 26, 318, 1.66, .02, .16, .84);
  // Accelerating harmonics cut to silence just ahead of the downbeat.
  for (const hz of [70, 147, 220, 294]) {
    yield* layer(out, 0, 351, (t, x) => {
      const p = TAU * hz * t * (1 + .32 * x ** 3);
      return .104 * x * Math.min(1, (1 - x) * 19) * (sin(p) + .47 * sin(p * 1.012));
    });
  }
  for (const note of [74, 81, 86]) {
    const omega = TAU * pitch(note);
    yield* layer(out, 46, 310, (t, x) =>
      .063 * x ** 3 * Math.min(1, (1 - x) * 30) * sin(omega * t));
  }
}

function* burst(out, random, at, level) {
  yield* hit(out, at, 61, 211, 548, level);
  yield* hit(out, at + 7, 141, 314, 245, .51 * level);
  yield* air(out, random, at, 143, 1.12 * level, .86, .17, .045);
  yield* air(out, random, at, 660, 1.38 * level, .28, .014, .068);
  yield* air(out, random, at + 15, 420, .34 * level, .96, .24, .14);
}

function* shimmer(out, random, at, ms, level) {
  const notes = [81, 86, 88, 90, 93, 95, 98];
  for (let i = 0; i < 17; i++) {
    const x = (i + .32 * random()) / 17;
    const note = notes[Math.floor((1 + random()) * notes.length / 2)];
    yield* crystal(out, at + x * ms, note, 239 + x * 185, level * (1 - x * .76));
  }
}

function* rare(out, random, limited) {
  yield* burst(out, random, 0, .95);
  yield* chord(out, 12, [38, 50, 57, 66, 69, 74], 1220, .175);
  yield* crystal(out, 8, 81, 770, .27);
  yield* crystal(out, 35, 86, 990, .2);
  yield* shimmer(out, random, 36, limited ? 1240 : 764, .074);
  // A two-stage, slowly opening octave behind the initial hit and debris.
  for (const note of [50, 57, 62, 69, 78]) {
    const omega = TAU * pitch(note);
    yield* layer(out, 43, limited ? 1750 : 1310, (t, x) => {
      const p = omega * t + .12 * sin(TAU * 4.3 * t);
      return .092 * sin(PI * x) * (1 - x) * (sin(p) + .66 * sin(p * 1.009) + .3 * sin(p * 1.997));
    });
  }
  if (limited) {
    yield* air(out, random, 50, 373, 1.01, .025, .45, .86);
    yield* burst(out, random, 415, .53);
    yield* chord(out, 415, [45, 50, 62, 69, 76, 78], 1400, .183);
    yield* crystal(out, 431, 90, 1260, .22);
    yield* crystal(out, 553, 93, 1370, .13);
  }
}

function* victory(out, random) {
  // A short pickup and a broad final resolution.
  yield* chord(out, 0, [43, 55, 66, 71], 530, .154);
  yield* chord(out, 237, [45, 57, 64, 73], 453, .148);
  yield* air(out, random, 65, 437, .96, .02, .66, .85);
  yield* burst(out, random, 502, .64);
  yield* chord(out, 508, [38, 50, 57, 62, 66, 76], 1560, .194);
  for (const [i, note] of [74, 78, 81, 83, 86].entries()) {
    yield* crystal(out, i * 127, note, i === 4 ? 1200 : 449, .23);
  }
  yield* shimmer(out, random, 560, 1230, .07);
}

// Parallel damped comb filters and three all-pass diffusers give the impact a tail.
function* room(out, amount) {
  const reflection = new Float32Array(out.length);
  for (const lag of [683, 857, 1009, 1151, 1231, 1427]) {
    const delay = new Float32Array(lag);
    let low = 0;
    for (let i = 0; i < out.length; i++) {
      const index = i % lag;
      low += .53 * (delay[index] - low);
      reflection[i] += low * .34;
      delay[index] = out[i] + .76 * low;
    }
    yield;
  }
  for (const lag of [197, 347, 479]) {
    const delay = new Float32Array(lag);
    for (let i = 0; i < out.length; i++) {
      const index = i % lag;
      const v = delay[index] - .63 * reflection[i];
      delay[index] = reflection[i] + .63 * v;
      reflection[i] = v;
    }
    yield;
  }
  for (let i = 0; i < out.length; i++) out[i] += reflection[i] * amount;
}

export function* renderCue(name) {
  const [ms, peak, space] = mix[name];
  const out = new Float32Array(frames(ms));
  const random = noise(name);
  switch (name) {
    case "deal":
      yield* air(out, random, 0, 310, .62, .09, .61, .31);
      for (const at of [0, 51, 96, 128, 154]) yield* flick(out, random, at, .47, 176 + at);
      yield* hit(out, 191, 121, 115, 166, .32);
      break;
    case "n":
      yield* flick(out, random, 0, 1, 180);
      break;
    case "r":
      yield* flick(out, random, 0, 1, 263);
      yield* crystal(out, 26, 81, 150, .093);
      break;
    case "spark":
      yield* flick(out, random, 0, .84, 210);
      yield* crystal(out, 12, 78, 263, .19);
      yield* crystal(out, 59, 86, 235, .14);
      break;
    case "sr":
      yield* hit(out, 0, 105, 197, 276, .55);
      yield* air(out, random, 0, 264, .78, .67, .12, .092);
      yield* chord(out, 9, [57, 66, 74], 461, .142);
      yield* crystal(out, 9, 78, 465, .19);
      yield* crystal(out, 69, 81, 505, .125);
      break;
    case "charge": yield* build(out, random); break;
    case "ur":
    case "limited": yield* rare(out, random, name === "limited"); break;
    case "complete": yield* victory(out, random); break;
  }
  if (space) yield* room(out, space);
  const fade = Math.min(frames(145), Math.floor(out.length * .18));
  let max = 0;
  for (let i = 0; i < out.length; i++) {
    const x = Math.min(1, (out.length - 1 - i) / fade);
    out[i] = tanh(out[i] * 1.18) * (.5 - .5 * cos(PI * x));
    max = Math.max(max, Math.abs(out[i]));
  }
  const scale = peak / max;
  for (let i = 0; i < out.length; i++) out[i] *= scale;
  return out;
}
