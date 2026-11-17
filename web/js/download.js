// One download at a time (DownloadCenter.kt): a chosen folder where the browser allows it,
// otherwise one ZIP per pack with the same folder layout inside.
import { describe, isAbort } from "./api.js";
import { Downloader } from "./downloader.js";
import { collectionPath } from "./naming.js";
import { api, emit } from "./state.js";
import {
  DirectoryFolder, MemoryFolder, canPickFolder, ensurePermission, loadFolderHandle, saveBlob, storeFolderHandle,
} from "./storage.js";

export const status = {
  running: false,
  message: "",
  done: 0,
  total: 0,
  /** Shown after a run finishes, until dismissed. */
  summary: null,
  failures: [],
};

export const save = {
  /** "folder" or "zip". */
  mode: canPickFolder() ? "folder" : "zip",
  folder: null,
};

const MODE_KEY = "diica.saveMode";
try {
  const stored = localStorage.getItem(MODE_KEY);
  if (stored === "zip" || (stored === "folder" && canPickFolder())) save.mode = stored;
} catch {
  // Storage can be blocked; the default applies.
}

export async function restoreFolder() {
  if (!canPickFolder()) return;
  save.folder = await loadFolderHandle();
  emit();
}

export function setMode(mode) {
  save.mode = mode === "folder" && canPickFolder() ? "folder" : "zip";
  try {
    localStorage.setItem(MODE_KEY, save.mode);
  } catch {
    // Remembered for this visit only.
  }
  emit();
}

/** Ask for a folder (must run from a click). Resolves true when one was chosen. */
export async function chooseFolder() {
  try {
    const handle = await window.showDirectoryPicker({ id: "diica", mode: "readwrite", startIn: "pictures" });
    save.folder = handle;
    await storeFolderHandle(handle);
    setMode("folder");
    return true;
  } catch (error) {
    if (error?.name !== "AbortError") showSummary(`无法使用这个文件夹：${describe(error)}`);
    return false;
  }
}

const downloader = new Downloader({ api });
let controller = null;
let wakeLock = null;

function progress(message, done, total) {
  if (message.startsWith("失败：") || message.startsWith("缺少图片链接：")) status.failures.push(message);
  Object.assign(status, { message, done, total });
  emit();
}

function showSummary(summary) {
  Object.assign(status, { running: false, message: summary, done: 0, total: 0, summary, failures: [] });
  emit();
}

const zipName = (collection) => `${collectionPath(collection)[1]}.zip`;

/** The save root for a run, or null when the user declined. Call straight from a click. */
async function saveRoot() {
  if (save.mode !== "folder") return new MemoryFolder();
  if (!save.folder && !(await chooseFolder())) return null;
  if (!(await ensurePermission(save.folder))) {
    showSummary("没有获得文件夹的写入权限。");
    return null;
  }
  return new DirectoryFolder(save.folder);
}

/** job: { packs } for whole packs, or { pack, items, context } for selected cards. */
export async function startDownload(job) {
  if (status.running) return;
  const root = await saveRoot();
  if (!root) return;
  const zip = root instanceof MemoryFolder;
  controller = new AbortController();
  const signal = controller.signal;
  const label = job.packs ? `下载 ${job.packs.length} 个卡包` : `下载 ${job.items.length} 张卡片`;
  Object.assign(status, { running: true, message: `${label}…`, done: 0, total: 0, summary: null, failures: [] });
  emit();
  wakeLock = await navigator.wakeLock?.request("screen").catch(() => null);
  const pack = async (collection) => {
    if (!zip || root.isEmpty()) return;
    saveBlob(root.toZip(), zipName(collection));
    root.clear();
    progress(`已打包：${zipName(collection)}`, status.done, status.total);
  };
  try {
    let stats;
    if (job.packs) {
      stats = await downloader.downloadCollections(job.packs, root, progress, { signal, afterPack: pack });
    } else {
      stats = await downloader.downloadSelectedItems(job.pack, job.items, root, progress, { context: job.context, signal });
      await pack(job.pack);
    }
    const summary = `下载完成：新保存 ${stats.saved}，跳过 ${stats.skipped}，失败 ${stats.failed}。`;
    Object.assign(status, { running: false, message: summary, done: status.total, summary, failures: status.failures.slice(0, 8) });
  } catch (error) {
    const summary = isAbort(error)
      ? zip ? "已取消。" : "已取消。再次下载会跳过已完成的文件。"
      : `下载失败：${describe(error)}`;
    Object.assign(status, { running: false, message: summary, done: 0, total: 0, summary, failures: [] });
  } finally {
    controller = null;
    wakeLock?.release().catch(() => {});
    wakeLock = null;
    emit();
  }
}

export function cancelDownload() {
  if (!controller) return;
  status.message = "正在取消下载…";
  controller.abort();
  emit();
}

export function dismissDownload() {
  if (status.running) return;
  Object.assign(status, { message: "", done: 0, total: 0, summary: null, failures: [] });
  emit();
}
