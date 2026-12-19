import { readFileSync, statSync } from "node:fs";
import { runInNewContext } from "node:vm";
import { assertTrue, test } from "./harness.js";

test("service worker installs only application files and artwork, with no media requests", async () => {
  const handlers = {};
  const location = new URL("https://example.test/collection/sw.js");
  const shell = [];
  const self = { location, addEventListener(type, fn) { handlers[type] = fn; }, skipWaiting() {} };
  const caches = { open: async () => ({ addAll(files) { shell.push(...files); } }) };
  const source = readFileSync(new URL("../sw.js", import.meta.url), "utf8");
  runInNewContext(source, { URL, self, caches });
  let installed;
  handlers.install({ waitUntil(promise) { installed = promise; } });
  await installed;
  assertTrue(shell.includes("js/sound.js"));
  assertTrue(shell.includes("js/sound-design.js"));
  for (const path of shell) {
    assertTrue(path === "./" || /\.(?:html|css|js|webmanifest|png|webp)$/.test(path), path);
    statSync(new URL("../" + path, import.meta.url));
  }
  let intercepted = false;
  handlers.fetch({
    request: { method: "GET", url: new URL("./unlisted", location), destination: "audio" },
    respondWith() { intercepted = true; },
  });
  assertTrue(!intercepted);
});
