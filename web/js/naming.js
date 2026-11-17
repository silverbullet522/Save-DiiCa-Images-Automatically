// File naming rules shared with the desktop app (downloader.py) and Android (Naming.kt).

export const BACK_FOLDER = "卡背";
export const BACK_INDEX = "backs.json";
export const BACK_PREFIX = "back-";

/** Image MIME types we save, in the order existing files are looked up. */
export const IMAGE_EXTENSIONS = new Map([
  ["image/png", ".png"],
  ["image/jpeg", ".jpg"],
  ["image/webp", ".webp"],
  ["image/gif", ".gif"],
  ["image/avif", ".avif"],
]);

const INVALID_CHARS = /[<>:"/\\|?*\x00-\x1f]/g;
const RESERVED = /^(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(?:\..*)?$/i;
// Python's \s and \d are Unicode-aware; \p{Z} and \p{Nd} match them here.
const WHITESPACE = /[\s\p{Z}]+/gu;
const TRAILING_DOTS = /[. ]+$/u;
// "(?<![A-Za-z0-9])" in the other apps; a consumed prefix keeps older Safari working.
const CARD_CODE = /(^|[^A-Za-z0-9])([A-Za-z]+)(\p{Nd}+)(?![A-Za-z0-9])/u;
const PACK_NOTE = /【[^】]*】/g;
const PERSON_EDGES = /^[ \-_・]+|[ \-_・]+$/gu;

const fold = (text) => text.toLowerCase();
const takeCodePoints = (text, limit) => Array.from(text).slice(0, limit).join("");
const pad = (number) => String(number).padStart(2, "0");

export function safeName(value, fallback = "未命名", limit = 75) {
  let result = String(value ?? "").replace(INVALID_CHARS, "_").trim().replace(TRAILING_DOTS, "");
  result = takeCodePoints(result.replace(WHITESPACE, " "), limit).replace(TRAILING_DOTS, "");
  if (!result) result = fallback;
  if (RESERVED.test(result)) result = "_" + result;
  return result;
}

/** "[250101]" for the public date in local time, as the gallery shows it. */
export function datePrefix(timestampMs) {
  if (timestampMs == null) return "";
  const date = new Date(timestampMs);
  if (Number.isNaN(date.getTime())) return "";
  return `[${pad(date.getFullYear() % 100)}${pad(date.getMonth() + 1)}${pad(date.getDate())}]`;
}

/** 艺人 / [公开日期]卡包名, below the save root. */
export function collectionPath(collection) {
  return [safeName(collection.artist), datePrefix(collection.publishedAtMs) + safeName(collection.title)];
}

/** File name stems by card ID: the card title, with " (2)", " (3)" for repeats in pack order. */
export function cardFileNames(items) {
  const names = new Map();
  const seen = new Map();
  for (const item of items) {
    if (names.has(item.id)) continue;
    const base = safeName(item.title);
    const count = (seen.get(fold(base)) ?? 0) + 1;
    seen.set(fold(base), count);
    names.set(item.id, count === 1 ? base : `${base} (${count})`);
  }
  return names;
}

/** Person, code and number of "伊達さゆり UR001【Pack】" or "【Pack】SR001"; null without a code. */
export function cardParts(title) {
  const text = String(title).replace(PACK_NOTE, " ");
  const match = CARD_CODE.exec(text);
  if (!match) return null;
  const start = match.index + match[1].length;
  const person = text.slice(0, start).trim().split(WHITESPACE).filter(Boolean).join(" ")
    .replace(PERSON_EDGES, "");
  return { person, code: match[2], number: match[3] };
}

/** What sets these cards apart: person and rarity code, e.g. "伊達さゆり UR" or "UR". */
export function backLabel(members) {
  const parts = members.map((item) => cardParts(item.title));
  if (parts.every((part) => part !== null)) {
    const people = new Set(parts.map((part) => part.person));
    const codes = [...new Set(parts.map((part) => part.code))];
    const person = people.size === 1 ? [...people][0] : "";
    return `${person} ${codes.join("・")}`.trim();
  }
  const titles = [...new Set(members.map((item) => item.title))];
  if (titles.length === 1) return titles[0];
  const rarities = [...new Set(members.map((item) => item.rarity).filter(Boolean))];
  return rarities.join("・") || "其他";
}

/** File name stems per back design (Map key → stem); a card's own back keeps its number when labels clash. */
export function backBases(groups) {
  const labels = new Map([...groups].map(([key, members]) => [key, backLabel(members)]));
  const uses = new Map();
  for (const label of labels.values()) uses.set(label, (uses.get(label) ?? 0) + 1);
  const bases = new Map();
  for (const [key, members] of groups) {
    let label = labels.get(key);
    const parts = members.length === 1 ? cardParts(members[0].title) : null;
    if (uses.get(label) > 1 && parts) label = `${parts.person} ${parts.code}${parts.number}`.trim();
    bases.set(key, BACK_PREFIX + safeName(label));
  }
  return bases;
}
