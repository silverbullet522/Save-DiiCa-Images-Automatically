// Native clients use exactly the samples synthesized by the Web Audio client.
import { mkdirSync, readFileSync, writeFileSync } from "node:fs";
import { parseArgs } from "node:util";
import { CUES, RATE, renderCue } from "../web/js/sound-design.js";

const { values: { check, demo } } = parseArgs({
  options: { check: { type: "boolean" }, demo: { type: "boolean" } },
});
const folder = new URL("../assets/sounds/", import.meta.url);

function render(name) {
  const work = renderCue(name);
  let result;
  do { result = work.next(); } while (!result.done);
  return result.value;
}

function wav(samples) {
  const data = Buffer.alloc(44 + samples.length * 2);
  data.write("RIFF", 0);
  data.writeUInt32LE(data.length - 8, 4);
  data.write("WAVEfmt ", 8);
  data.writeUInt32LE(16, 16);
  data.writeUInt16LE(1, 20); // PCM
  data.writeUInt16LE(1, 22); // mono
  data.writeUInt32LE(RATE, 24);
  data.writeUInt32LE(RATE * 2, 28);
  data.writeUInt16LE(2, 32);
  data.writeUInt16LE(16, 34);
  data.write("data", 36);
  data.writeUInt32LE(data.length - 44, 40);
  for (const [i, sample] of samples.entries()) {
    data.writeInt16LE(Math.round(sample * 32767), 44 + i * 2);
  }
  return data;
}

function verify(file, expected) {
  const actual = readFileSync(file);
  if (actual.length !== expected.length || !actual.subarray(0, 44).equals(expected.subarray(0, 44))) {
    throw Error(`Invalid WAV header or frame count in ${file.pathname}`);
  }
  // Tolerate one quantization step for cross-platform floating-point rounding.
  for (let i = 44; i < expected.length; i += 2) {
    if (Math.abs(actual.readInt16LE(i) - expected.readInt16LE(i)) > 1) {
      throw Error(`Audio mismatch in ${file.pathname} at frame ${(i - 44) / 2}`);
    }
  }
}

function peak(samples) {
  let level = 0;
  for (const sample of samples) level = Math.max(level, Math.abs(sample));
  return level;
}

function listeningReel(sounds) {
  // A single UR, followed by ten pulls ending in a Limited, then set completion.
  const events = [[0, "deal", .75], [410, "charge", .72], [820, "ur", .83], [2950, "deal", .75]];
  const ten = ["n", "r", "sr", "n", "r", "spark", "n", "r", "n", "limited"];
  const hit = 3450 + (ten.length - 1) * 160;
  events.push([hit - 410, "charge", .72], [hit + 2160, "complete", .83]);
  ten.forEach((name, i) => {
    const time = 3450 + i * 160;
    events.push([time, name, time === hit ? .83 : time >= hit - 500 ? .18 : .55]);
  });
  const parts = events.map(([ms, name, gain]) => [Math.round(ms * RATE / 1000), sounds.get(name), gain]);
  const out = new Float32Array(Math.max(...parts.map(([at, samples]) => at + samples.length)));
  for (const [at, samples, gain] of parts) {
    for (let i = 0; i < samples.length; i++) out[at + i] += gain * samples[i];
  }
  const scale = .94 / Math.max(.94, peak(out));
  return out.map(sample => sample * scale);
}

if (RATE !== 24000 || new Set(CUES).size !== 9) throw Error("Expected nine 24 kHz draw cues");
const sounds = new Map(CUES.map(name => [name, render(name)]));
if (!check) mkdirSync(folder, { recursive: true });
for (const [name, samples] of sounds) {
  const level = peak(samples);
  if (!(level > 0 && level <= 1)) throw Error(`Invalid peak in ${name}: ${level}`);
  const file = new URL(name + ".wav", folder);
  const encoded = wav(samples);
  if (check) verify(file, encoded);
  else writeFileSync(file, encoded);
  console.log(`${check ? "checked" : "wrote"} ${name}.wav  ${(samples.length / RATE).toFixed(3)}s  ${(20 * Math.log10(level)).toFixed(1)} dBFS`);
}
if (demo) {
  const build = new URL("../build/", import.meta.url);
  mkdirSync(build, { recursive: true });
  writeFileSync(new URL("draw-sounds-demo.wav", build), wav(listeningReel(sounds)));
  console.log("wrote build/draw-sounds-demo.wav");
}
