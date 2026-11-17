// Folders the downloader writes into (the StorageFolder of Storage.kt), all async:
//   fileSize(name) → size or null · subfolder(name, create) → folder or null
//   write(name, bytes) replaces the file · readText(name) → text or null
import { IMAGE_EXTENSIONS } from "./naming.js";
import { ZipWriter } from "./zip.js";

/** The first saved image called base plus one of the known extensions, if any. */
export async function savedVariant(folder, base) {
  for (const extension of IMAGE_EXTENSIONS.values()) {
    if (((await folder.fileSize(base + extension)) ?? 0) > 0) return base + extension;
  }
  return null;
}

const encoder = new TextEncoder();
const asBytes = (data) => (typeof data === "string" ? encoder.encode(data) : data);

/** An in-memory folder: the contents of one ZIP, or a test fixture. */
export class MemoryFolder {
  constructor(name = "") {
    this.name = name;
    this.children = new Map();
  }

  async fileSize(name) {
    const child = this.children.get(name);
    return child instanceof Uint8Array ? child.length : null;
  }

  async subfolder(name, create) {
    let child = this.children.get(name);
    if (child instanceof MemoryFolder) return child;
    if (child !== undefined || !create) {
      if (child !== undefined && create) throw new Error(`无法创建文件夹：${name}`);
      return null;
    }
    child = new MemoryFolder(name);
    this.children.set(name, child);
    return child;
  }

  async write(name, data) {
    if (this.children.get(name) instanceof MemoryFolder) throw new Error(`无法写入：${name}`);
    this.children.set(name, asBytes(data));
  }

  async readText(name) {
    const child = this.children.get(name);
    return child instanceof Uint8Array ? new TextDecoder().decode(child) : null;
  }

  /** Every file below this folder as [path, bytes], in write order. */
  *files(prefix = "") {
    for (const [name, child] of this.children) {
      if (child instanceof MemoryFolder) yield* child.files(`${prefix}${name}/`);
      else yield [prefix + name, child];
    }
  }

  isEmpty() {
    return this.children.size === 0;
  }

  clear() {
    this.children.clear();
  }

  toZip() {
    const zip = new ZipWriter();
    for (const [path, bytes] of this.files()) zip.add(path, bytes);
    return zip.blob();
  }
}

const missing = (error) => error?.name === "NotFoundError" || error?.name === "TypeMismatchError";

/** A folder the user picked (File System Access API). */
export class DirectoryFolder {
  constructor(handle) {
    this.handle = handle;
    this.name = handle.name;
  }

  async fileSize(name) {
    try {
      return (await (await this.handle.getFileHandle(name)).getFile()).size;
    } catch (error) {
      if (missing(error)) return null;
      throw error;
    }
  }

  async subfolder(name, create) {
    try {
      return new DirectoryFolder(await this.handle.getDirectoryHandle(name, { create }));
    } catch (error) {
      if (!create && missing(error)) return null;
      throw error;
    }
  }

  /** Written to a swap file and moved into place on close, like the other apps' ".part". */
  async write(name, data) {
    const file = await this.handle.getFileHandle(name, { create: true });
    const writable = await file.createWritable();
    try {
      await writable.write(asBytes(data));
      await writable.close();
    } catch (error) {
      await writable.abort().catch(() => {});
      throw error;
    }
  }

  async readText(name) {
    try {
      return await (await (await this.handle.getFileHandle(name)).getFile()).text();
    } catch (error) {
      if (missing(error)) return null;
      throw error;
    }
  }
}

export const canPickFolder = () => typeof window !== "undefined" && typeof window.showDirectoryPicker === "function";

// The chosen folder survives reloads in IndexedDB; the browser asks again for permission.
const DB_NAME = "diica";
const STORE = "settings";

function openDb() {
  return new Promise((resolve, reject) => {
    const request = indexedDB.open(DB_NAME, 1);
    request.onupgradeneeded = () => request.result.createObjectStore(STORE);
    request.onsuccess = () => resolve(request.result);
    request.onerror = () => reject(request.error);
  });
}

async function setting(mode, key, value) {
  const db = await openDb();
  try {
    return await new Promise((resolve, reject) => {
      const transaction = db.transaction(STORE, mode);
      const store = transaction.objectStore(STORE);
      const request = mode === "readonly" ? store.get(key) : value === undefined ? store.delete(key) : store.put(value, key);
      transaction.oncomplete = () => resolve(request.result);
      transaction.onerror = () => reject(transaction.error);
      transaction.onabort = () => reject(transaction.error);
    });
  } finally {
    db.close();
  }
}

export async function loadFolderHandle() {
  try {
    return (await setting("readonly", "folder")) ?? null;
  } catch {
    return null;
  }
}

export async function storeFolderHandle(handle) {
  try {
    await setting("readwrite", "folder", handle ?? undefined);
  } catch {
    // Private windows may refuse storage; the folder then lasts for this visit only.
  }
}

/** Ask (within a click) for write access to a stored folder; true when granted. */
export async function ensurePermission(handle) {
  const options = { mode: "readwrite" };
  if ((await handle.queryPermission?.(options)) === "granted") return true;
  return (await handle.requestPermission?.(options)) === "granted";
}

/** Hand a finished file to the browser's downloads. */
export function saveBlob(blob, fileName) {
  const url = URL.createObjectURL(blob);
  const link = document.createElement("a");
  link.href = url;
  link.download = fileName;
  link.rel = "noopener";
  document.body.append(link);
  link.click();
  link.remove();
  // Long enough for the browser to start reading a large archive.
  setTimeout(() => URL.revokeObjectURL(url), 120_000);
}
