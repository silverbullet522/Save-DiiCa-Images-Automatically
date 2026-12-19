// Keeps the app's own files for offline starts. API answers and remote artist images are never cached:
// the network is always asked first, so updates and new packs show up straight away.
const CACHE = "diica-shell-__BUILD__";
const SHELL = [
  "./",
  "index.html",
  "manifest.webmanifest",
  "css/app.css",
  "css/draw.css",
  "js/app.js",
  "js/api.js",
  "js/catalog.js",
  "js/dom.js",
  "js/download.js",
  "js/downloader.js",
  "js/draw.js",
  "js/draw-book.js",
  "js/md5.js",
  "js/motion.js",
  "js/naming.js",
  "js/preferences.js",
  "js/sound.js",
  "js/sound-design.js",
  "js/state.js",
  "js/storage.js",
  "js/zip.js",
  "js/views/album.js",
  "js/views/artists.js",
  "js/views/detail.js",
  "js/views/draw.js",
  "js/views/packs.js",
  "js/views/preview.js",
  "icons/collection-stage.webp",
  "icons/collection-night.webp",
  "icons/draw/stage.webp",
  "icons/draw/sealed.webp",
  "icons/draw/n.webp",
  "icons/draw/r.webp",
  "icons/draw/sr.webp",
  "icons/draw/ur.webp",
  "icons/draw/limited.webp",
  "icons/icon-192.png",
  "icons/icon-512.png",
  "icons/maskable-512.png",
  "icons/apple-touch-icon.png",
];
const paths = new Set(SHELL.map((file) => new URL(file, self.location.href).pathname));

self.addEventListener("install", (event) => {
  event.waitUntil(caches.open(CACHE).then((cache) => cache.addAll(SHELL)).then(() => self.skipWaiting()));
});

self.addEventListener("activate", (event) => {
  event.waitUntil((async () => {
    for (const name of await caches.keys()) {
      if (name.startsWith("diica-") && name !== CACHE) await caches.delete(name);
    }
    await self.clients.claim();
  })());
});

self.addEventListener("fetch", (event) => {
  const { request } = event;
  const url = new URL(request.url);
  if (request.method !== "GET" || url.origin !== self.location.origin) return;
  if (!paths.has(url.pathname)) return;
  event.respondWith((async () => {
    try {
      // Revalidate every file, so an update never mixes old and new modules from the HTTP cache.
      const response = await fetch(new Request(request.url, { cache: "no-cache", credentials: "same-origin" }));
      if (response.status === 200 && response.type === "basic") {
        const copy = response.clone();
        caches.open(CACHE).then((cache) => cache.put(request, copy)).catch(() => {});
      }
      return response;
    } catch (error) {
      const cached = await caches.match(request, { ignoreSearch: true });
      if (cached) return cached;
      if (request.mode === "navigate") {
        const shell = await caches.match("./");
        if (shell) return shell;
      }
      throw error;
    }
  })());
});
