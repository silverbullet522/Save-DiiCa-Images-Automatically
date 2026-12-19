// Simulation only. The local gallery, selected downloads and server data stay untouched.
import { rarityTier } from "./catalog.js";

const levels = [
  ["limited", "Limited", 1],
  ["ultra", "UR", 3],
  ["super", "SR", 12],
  ["rare", "R", 29],
  ["normal", "N", 55],
];

/** Only the complete, unfiltered pack can determine the weights. Match the gallery's last-record wins rule. */
export function buildPool(detail) {
  if (!detail.complete || detail.loading || detail.error || detail.cursor != null) return null;
  const cards = new Map();
  for (const item of detail.items) {
    if (item?.id != null && String(item.id).trim()) cards.set(String(item.id), item);
  }
  const tiers = levels.map(([tier, code, weight]) => ({ tier, code, weight, cards: [] }));
  for (const item of cards.values()) tiers.find((entry) => entry.tier === rarityTier(item.rarity)).cards.push(item);
  const active = tiers.filter((entry) => entry.cards.length);
  const totalWeight = active.reduce((total, entry) => total + entry.weight, 0);
  for (const entry of active) entry.probability = entry.weight / totalWeight;
  return { size: cards.size, tiers: active, totalWeight };
}

/** The count and collection belong to a pack for the lifetime of the page. */
export function drawSession() {
  return { total: 0, seen: new Set() };
}

/** Choose the rarity and then the card, independently with replacement on each pull. */
export function drawCards(pool, session, count, random = Math.random) {
  if (!pool?.size || (count !== 1 && count !== 10)) return [];
  const results = [];
  for (let index = 0; index < count; index++) {
    const ticket = random() * pool.totalWeight;
    let edge = 0;
    const { tier, code, cards } = pool.tiers.find((entry) => {
      edge += entry.weight;
      return ticket < edge;
    });
    const item = cards[Math.floor(random() * cards.length)];
    const id = String(item.id);
    results.push({ item, tier, code, isNew: !session.seen.has(id) });
    session.seen.add(id);
    session.total++;
  }
  return results;
}

/** Duplicate draws need distinct positions, even when they reference the same card. */
export function previewSlots(results, batch) {
  return results.map(({ item }, index) => ({ ...item, id: `slot-${batch}-${index}` }));
}
