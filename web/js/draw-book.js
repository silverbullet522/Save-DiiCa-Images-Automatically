// A separate database keeps gallery downloads and the simulation independent.
// The pack ID belongs to the originating service, even if an artist's name changes.
import { prepareRound } from "./draw.js";

export const bookKey = (artistKey, packId) => JSON.stringify([artistKey.split(":")[0], String(packId)]);

let connection;
function openBook() {
  if (connection) return connection;
  connection = new Promise((resolve, reject) => {
    const request = indexedDB.open("diica-draw", 1);
    request.onupgradeneeded = () => {
      const db = request.result;
      db.createObjectStore("progress");
      db.createObjectStore("rounds");
      db.createObjectStore("pools");
    };
    let blocked = false;
    request.onblocked = () => {
      blocked = true;
      reject(new Error("数据库已在其他页面打开。"));
    };
    request.onerror = () => reject(request.error);
    request.onsuccess = () => {
      const db = request.result;
      if (blocked) return db.close();
      db.onversionchange = () => { db.close(); connection = null; };
      db.onclose = () => { connection = null; };
      resolve(db);
    };
  }).catch((error) => {
    connection = null;
    throw error;
  });
  return connection;
}

export function storageMessage(error) {
  return error?.name === "QuotaExceededError" ? "本机空间不足，请释放空间后重试。"
    : "无法访问本机抽卡记录，请允许网站存储后重试。";
}

/** Summaries are independent of the potentially long history and the larger card indexes. */
async function read(store, key) {
  const db = await openBook();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(store);
    const table = tx.objectStore(store);
    const request = key == null ? table.getAll() : table.get(key);
    tx.onabort = () => reject(tx.error);
    tx.oncomplete = () => resolve(request.result);
  });
}

export const readProgress = () => read("progress");
export const readPool = (key) => read("pools", key);

/** Serialize even across tabs. Reveal only after both the history and counts have committed. */
export async function saveRound(key, pool, count, artist, pack, savePool) {
  const db = await openBook();
  return new Promise((resolve, reject) => {
    const tx = db.transaction(["progress", "rounds", "pools"], "readwrite");
    const summary = tx.objectStore("progress");
    const previous = summary.get(key);
    let batch, issue;
    tx.oncomplete = () => resolve(batch);
    tx.onabort = () => reject(issue ?? tx.error);
    previous.onsuccess = () => {
      try {
        batch = prepareRound(pool, previous.result, count);
        Object.assign(batch.progress, { key, artist, pack });
        if (savePool || !previous.result) tx.objectStore("pools").put(pool.items, key);
        tx.objectStore("rounds").add(batch.round, [key, batch.progress.total]);
        summary.put(batch.progress, key);
      } catch (error) {
        issue = error;
        tx.abort();
      }
    };
  });
}

/** Pages ordered by draw number avoid timestamp ties, clock changes and truncation. */
export async function readRounds(key, before = Number.MAX_SAFE_INTEGER, limit = 12) {
  const db = await openBook();
  return new Promise((resolve, reject) => {
    const rows = [];
    const tx = db.transaction("rounds");
    tx.onabort = () => reject(tx.error);
    tx.oncomplete = () => resolve(rows);
    const range = IDBKeyRange.bound([key, 0], [key, before], false, true);
    const request = tx.objectStore("rounds").openCursor(range, "prev");
    request.onsuccess = () => {
      const cursor = request.result;
      if (cursor) {
        rows.push(cursor.value);
        if (rows.length < limit) cursor.continue();
      }
    };
  });
}
