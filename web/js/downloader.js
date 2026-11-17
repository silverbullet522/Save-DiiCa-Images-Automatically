// Saves packs and cards with the desktop app's folder layout, skip and retry rules (Downloader.kt).
import { DownloadError, describe, isAbort, mimeOf, originalUrl, sleep, throwIfAborted } from "./api.js";
import { md5 } from "./md5.js";
import {
  BACK_FOLDER, BACK_INDEX, IMAGE_EXTENSIONS, backBases, cardFileNames, collectionPath,
} from "./naming.js";
import { savedVariant } from "./storage.js";

export const newStats = () => ({ saved: 0, skipped: 0, failed: 0 });

const stem = (name) => (name.includes(".") ? name.slice(0, name.lastIndexOf(".")) : name);

export class Downloader {
  /**
   * api: an Api (detail pages and back previews); fetch/pause: network and retry wait;
   * fetchDetail: how a whole pack is read (tests replace it).
   */
  constructor({
    api,
    fetch = (...args) => globalThis.fetch(...args),
    pause = (attempt, signal) => sleep(attempt * 1000, signal),
    fetchDetail = (collection, signal) => api.detail(collection, signal),
  }) {
    this.api = api;
    this.fetch = fetch;
    this.pause = pause;
    this.fetchDetail = fetchDetail;
  }

  /** Resolves true if saved, false if an existing image was skipped. */
  async downloadImage(uri, folder, base, signal) {
    if (await savedVariant(folder, base)) return false;
    if (typeof uri !== "string" || !uri.startsWith("https://")) throw new DownloadError("图片链接不是 HTTPS 地址。");
    const url = originalUrl(uri);
    for (let attempt = 1; attempt <= 3; attempt++) {
      throwIfAborted(signal);
      try {
        const response = await this.fetch(url, { headers: { Accept: "image/*" }, signal });
        if (!response.ok) throw new Error(`HTTP ${response.status}`);
        const mime = mimeOf(response);
        const extension = IMAGE_EXTENSIONS.get(mime);
        if (!extension) throw new DownloadError(`图片服务器返回了不支持的格式：${mime}`);
        const name = base + extension;
        if (((await folder.fileSize(name)) ?? 0) > 0) return false;
        const expected = Number(response.headers.get("Content-Length") ?? NaN);
        const bytes = new Uint8Array(await response.arrayBuffer());
        throwIfAborted(signal);
        if (bytes.length === 0) throw new DownloadError("图片服务器返回了空文件。");
        // Fewer bytes than announced is a cut-off transfer; more can be undone compression.
        if (Number.isFinite(expected) && bytes.length < expected) throw new DownloadError("图片下载不完整。");
        await folder.write(name, bytes);
        return true;
      } catch (error) {
        if (isAbort(error)) throw error;
        if (error instanceof DownloadError) {
          if (attempt === 3) throw error;
        } else if (error instanceof TypeError || /^HTTP \d+$/.test(error?.message ?? "")) {
          if (attempt === 3) throw new DownloadError(`图片下载失败：${describe(error)}`, { cause: error });
        } else {
          throw error; // a storage error: retrying will not help
        }
      }
      await this.pause(attempt, signal);
    }
    throw new Error("retry loop ended unexpectedly");
  }

  async writeDescription(folder, value) {
    if ((await folder.fileSize("description.txt")) != null) return false;
    await folder.write("description.txt", value);
    return true;
  }

  async packFolder(root, collection) {
    let folder = root;
    for (const name of collectionPath(collection)) {
      folder = await folder.subfolder(name, true);
      if (!folder) throw new Error(`无法创建文件夹：${name}`);
    }
    return folder;
  }

  async readBackIndex(folder) {
    const content = folder ? await folder.readText(BACK_INDEX) : null;
    if (content == null) return new Map();
    try {
      const backs = JSON.parse(content)?.backs;
      if (!backs || typeof backs !== "object" || Array.isArray(backs)) return new Map();
      return new Map(Object.entries(backs).filter(([, name]) => typeof name === "string"));
    } catch {
      return new Map();
    }
  }

  async writeBackIndex(folder, index) {
    // The layout of Python's json.dumps(..., ensure_ascii=False, indent=1).
    await folder.write(BACK_INDEX, JSON.stringify({ version: 1, backs: Object.fromEntries(index) }, null, 1));
  }

  /**
   * Save each distinct card back once, in the pack's 卡背 folder; resolves [done, total].
   * Backs are grouped by the bytes of their small preview (identical designs are identical
   * files) and named after what sets their cards apart. backs.json remembers which designs
   * are saved so reruns and selected-card downloads never store one twice.
   */
  async saveBacks(items, packFolder, progress, stats, doneBefore, totalBefore, signal) {
    let done = doneBefore;
    let total = totalBefore;
    const cards = items.filter((item) => item.backUri);
    if (cards.length === 0) return [done, total];
    throwIfAborted(signal);
    total += 1;
    progress(`读取卡背：${cards.length} 张卡`, done, total);
    let digests;
    try {
      digests = await this.digests(cards, signal);
    } catch (error) {
      if (!(error instanceof DownloadError)) throw error;
      // All or nothing, so a partial grouping never produces inconsistent names.
      stats.failed += 1;
      progress(`失败：卡背分组（${error.message}）`, done + 1, total);
      return [done + 1, total];
    }
    const groups = new Map();
    cards.forEach((item, index) => {
      const key = digests[index];
      if (!groups.has(key)) groups.set(key, []);
      groups.get(key).push(item);
    });
    done += 1;
    total += groups.size;
    let folder = await packFolder.subfolder(BACK_FOLDER, false);
    const index = await this.readBackIndex(folder);
    for (const [key, name] of [...index]) {
      if (((folder ? await folder.fileSize(name) : null) ?? 0) <= 0) index.delete(key);
    }
    const taken = new Set([...index.values()].map((name) => stem(name).toLowerCase()));
    const bases = backBases(groups);
    for (const [key, members] of groups) {
      throwIfAborted(signal);
      const known = index.get(key);
      if (known != null) {
        stats.skipped += 1;
        done += 1;
        progress(`已跳过：${stem(known)}`, done, total);
        continue;
      }
      folder ??= await packFolder.subfolder(BACK_FOLDER, true);
      const name = await this.freeName(bases.get(key), folder, taken);
      let message;
      try {
        const saved = await this.downloadImage(members[0].backUri, folder, name, signal);
        if (saved) stats.saved += 1;
        else stats.skipped += 1;
        const file = await savedVariant(folder, name);
        if (file) {
          index.set(key, file);
          await this.writeBackIndex(folder, index);
        }
        message = `${saved ? "已保存" : "已跳过"}：${name}`;
      } catch (error) {
        if (!(error instanceof DownloadError)) throw error;
        stats.failed += 1;
        message = `失败：${name}（${error.message}）`;
      }
      done += 1;
      progress(message, done, total);
    }
    return [done, total];
  }

  /** MD5 of each card's small back preview, four at a time. */
  async digests(cards, signal) {
    const results = new Array(cards.length);
    let next = 0;
    let failure = null;
    const worker = async () => {
      while (failure == null && next < cards.length) {
        const position = next++;
        const item = cards[position];
        try {
          results[position] = md5(await this.api.previewBytes(item.backSmallUri ?? item.backMediumUri ?? item.backUri, signal));
        } catch (error) {
          failure ??= error;
        }
      }
    };
    await Promise.all(Array.from({ length: Math.min(4, cards.length) }, worker));
    if (failure) throw failure;
    return results;
  }

  /** The first free name for base, numbered on clashes. */
  async freeName(base, folder, taken) {
    let name = base;
    let number = 2;
    while (taken.has(name.toLowerCase()) || (await savedVariant(folder, name))) {
      name = `${base} ${number}`;
      number += 1;
    }
    taken.add(name.toLowerCase());
    return name;
  }

  /**
   * Save the requested card fronts and their distinct backs, without cover or description.
   * context is the pack's cards in order (or a loaded prefix), so repeated titles get the
   * same numbered names as in a full-pack download.
   */
  async downloadSelectedItems(collection, items, root, progress, { context = [], signal } = {}) {
    const folder = await this.packFolder(root, collection);
    const names = cardFileNames([...context, ...items]);
    const stats = newStats();
    const total = items.length;
    for (const [position, item] of items.entries()) {
      throwIfAborted(signal);
      const name = names.get(item.id);
      let message;
      if (item.uri == null) {
        stats.failed += 1;
        message = `缺少图片链接：${name}`;
      } else {
        try {
          const saved = await this.downloadImage(item.uri, folder, name, signal);
          if (saved) stats.saved += 1;
          else stats.skipped += 1;
          message = `${saved ? "已保存" : "已跳过"}：${name}`;
        } catch (error) {
          if (!(error instanceof DownloadError)) throw error;
          stats.failed += 1;
          message = `失败：${name}（${error.message}）`;
        }
      }
      progress(message, position + 1, total);
    }
    await this.saveBacks(items, folder, progress, stats, items.length, total, signal);
    return stats;
  }

  /** afterPack(collection) runs once each pack is complete (the ZIP mode packs it up). */
  async downloadCollections(collections, root, progress, { signal, afterPack } = {}) {
    let total = collections.reduce((sum, collection) => sum + collection.itemCount + 2, 0);
    let completed = 0;
    const stats = newStats();
    for (const collection of collections) {
      throwIfAborted(signal);
      progress(`读取卡包：${collection.title}`, completed, total);
      const detail = await this.fetchDetail(collection, signal);
      const folder = await this.packFolder(root, detail.collection);
      if (await this.writeDescription(folder, detail.description)) stats.saved += 1;
      else stats.skipped += 1;
      completed += 1;
      progress(`保存描述：${detail.collection.title}`, completed, total);
      const names = cardFileNames(detail.items);
      const images = [["cover", detail.coverUri], ...detail.items.map((item) => [names.get(item.id), item.uri])];
      for (const [name, uri] of images) {
        throwIfAborted(signal);
        let message;
        if (uri == null) {
          stats.failed += 1;
          message = `缺少图片链接：${name}`;
        } else {
          try {
            const saved = await this.downloadImage(uri, folder, name, signal);
            if (saved) stats.saved += 1;
            else stats.skipped += 1;
            message = `${saved ? "已保存" : "已跳过"}：${name}`;
          } catch (error) {
            if (!(error instanceof DownloadError)) throw error;
            stats.failed += 1;
            message = `失败：${name}（${error.message}）`;
          }
        }
        completed += 1;
        progress(message, completed, total);
      }
      // Some collections contain fewer preview items than their itemCount.
      completed += Math.max(0, collection.itemCount - detail.items.length);
      [completed, total] = await this.saveBacks(detail.items, folder, progress, stats, completed, total, signal);
      await afterPack?.(detail.collection);
    }
    return stats;
  }
}
