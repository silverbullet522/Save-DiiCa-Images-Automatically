import { Api, DownloadError, Sources } from "../js/api.js";
import { Downloader } from "../js/downloader.js";
import { md5 } from "../js/md5.js";
import { MemoryFolder } from "../js/storage.js";
import { ZipWriter, crc32, readZip } from "../js/zip.js";
import { FakeFetch, assertEqual, assertRejects, assertTrue, noPause, reply, test } from "./harness.js";

const pack = { source: Sources.DiiCa, id: "pack-id", title: "Pack", artistId: "a", artist: "Artist", itemCount: 3, publishedAtMs: null };
const decode = (bytes) => new TextDecoder().decode(bytes);

/** Full images answer with their URL; small back previews share bytes per design. */
const network = () => new FakeFetch((url) => {
  if (url.includes("/small/")) return reply(url.split("/").slice(-2, -1)[0]);
  return reply(url);
});

const downloader = (http, detail = null) => new Downloader({
  api: new Api({ fetch: http.fetch, pause: noPause }),
  fetch: http.fetch,
  pause: noPause,
  fetchDetail: async () => detail,
});

const card = (id, title, back, rarity = "スーパーレア") => ({ id, title, uri: `https://example.org/${id}`, rarity,
  backUri: `https://example.org/back/${back}/${id}`, backSmallUri: `https://example.org/small/${back}/${id}` });

async function folderAt(root, ...path) {
  let folder = root;
  for (const name of path) folder = folder && (await folder.subfolder(name, false));
  return folder;
}

const names = (folder) => (folder ? [...folder.children.keys()].sort() : []);
const silent = () => {};

async function downloadPack(root, cards, http = network()) {
  const detail = { collection: pack, description: "", coverUri: "https://example.org/cover", items: cards };
  return downloader(http, detail).downloadCollections([pack], root, silent);
}

test("selected cards save only card images and skip when done", async () => {
  const root = new MemoryFolder();
  const cards = [{ id: "card-id", title: "Card", uri: "https://example.org/card" }];
  const stats = await downloader(new FakeFetch(() => reply("card image"))).downloadSelectedItems(pack, cards, root, silent);
  assertEqual(stats.saved, 1);
  const packFolder = await folderAt(root, "Artist", "Pack");
  assertEqual(decode(packFolder.children.get("Card.jpg")), "card image");
  assertEqual(names(packFolder), ["Card.jpg"]);
  const again = new FakeFetch(() => { throw new Error("no request expected"); });
  assertEqual((await downloader(again).downloadSelectedItems(pack, cards, root, silent)).skipped, 1);
  assertEqual(again.requests.length, 0);
});

test("full pack saves cover, description and card", async () => {
  const root = new MemoryFolder();
  const replies = [reply("cover"), reply("card")];
  const detail = { collection: pack, description: "Pack introduction", coverUri: "https://example.org/cover",
    items: [{ id: "card-id", title: "Card", uri: "https://example.org/card" }] };
  const stats = await downloader(new FakeFetch(() => replies.shift()), detail).downloadCollections([pack], root, silent);
  assertEqual(stats.saved, 3);
  const packFolder = await folderAt(root, "Artist", "Pack");
  assertEqual(decode(packFolder.children.get("description.txt")), "Pack introduction");
  assertEqual(decode(packFolder.children.get("cover.jpg")), "cover");
  assertEqual(decode(packFolder.children.get("Card.jpg")), "card");
});

test("interrupted image is retried, then skipped", async () => {
  const root = new MemoryFolder();
  const replies = [reply("broken", { failOnce: true }), reply("complete image")];
  const http = new FakeFetch(() => replies.shift());
  const subject = downloader(http);
  assertTrue(await subject.downloadImage("https://example.org/card", root, "Vol.2"));
  assertTrue(!(await subject.downloadImage("https://example.org/card", root, "Vol.2")));
  assertEqual(http.requests.length, 2);
  assertEqual(decode(root.children.get("Vol.2.jpg")), "complete image");
  assertEqual(names(root), ["Vol.2.jpg"]);
});

test("selected download uses pack order for repeated titles", async () => {
  const root = new MemoryFolder();
  const first = { id: "a", title: "SR001", uri: "https://example.org/a" };
  const second = { id: "b", title: "SR001", uri: "https://example.org/b" };
  await downloader(network()).downloadSelectedItems(pack, [second], root, silent, { context: [first, second] });
  assertEqual(names(await folderAt(root, "Artist", "Pack")), ["SR001 (2).jpg"]);
});

test("backs are saved once in their folder and named after person and rarity", async () => {
  const root = new MemoryFolder();
  const http = network();
  const stats = await downloadPack(root, [card("a", "伊達さゆり SR001【Pack】", "gold"),
    card("b", "伊達さゆり SR002【Pack】", "gold"), card("c", "【Pack】ペイトン尚未 UR001", "photo", "ウルトラレア")], http);
  const packFolder = await folderAt(root, "Artist", "Pack");
  const backFolder = await folderAt(packFolder, "卡背");
  assertEqual(names(backFolder), ["back-ペイトン尚未 UR.jpg", "back-伊達さゆり SR.jpg", "backs.json"]);
  assertTrue(names(packFolder).every((name) => !name.startsWith("back")));
  assertEqual(http.urls().filter((url) => url.includes("/back/")).length, 2);
  const index = JSON.parse(decode(backFolder.children.get("backs.json"))).backs;
  assertEqual(Object.values(index).sort(), ["back-ペイトン尚未 UR.jpg", "back-伊達さゆり SR.jpg"]);
  assertEqual(index[md5(new TextEncoder().encode("gold"))], "back-伊達さゆり SR.jpg");
  assertEqual(stats.failed, 0);
});

test("backs.json has the desktop app's layout", async () => {
  const root = new MemoryFolder();
  await downloadPack(root, [card("a", "SR001", "gold")]);
  const content = decode((await folderAt(root, "Artist", "Pack", "卡背")).children.get("backs.json"));
  const key = md5(new TextEncoder().encode("gold"));
  assertEqual(content, `{\n "version": 1,\n "backs": {\n  "${key}": "back-SR.jpg"\n }\n}`);
});

test("clashing back names are numbered", async () => {
  const root = new MemoryFolder();
  await downloadPack(root, [card("a", "SR001", "gold"), card("b", "SR002", "gold"),
    card("c", "SR003", "silver"), card("d", "SR004", "silver")]);
  assertEqual(names(await folderAt(root, "Artist", "Pack", "卡背")), ["back-SR 2.jpg", "back-SR.jpg", "backs.json"]);
});

test("rerun and selected download skip saved backs", async () => {
  const root = new MemoryFolder();
  const cards = [card("a", "SR001", "gold"), card("b", "SR002", "gold"), card("c", "UR001", "photo", "ウルトラレア")];
  await downloadPack(root, cards);
  const http = network();
  const again = await downloadPack(root, cards, http);
  // Small back previews are always read for grouping; full backs and fronts are not.
  assertTrue(http.urls().every((url) => !url.includes("/back/") && url !== "https://example.org/a"));
  assertEqual(again.saved, 0);
  const selected = await downloader(http).downloadSelectedItems(pack, [cards[1]], root, silent);
  assertEqual(selected.skipped, 2);
  assertEqual(names(await folderAt(root, "Artist", "Pack", "卡背")), ["back-SR.jpg", "back-UR.jpg", "backs.json"]);
});

test("back grouping failure keeps fronts and creates no back folder", async () => {
  const root = new MemoryFolder();
  const http = new FakeFetch((url) => (url.includes("/small/") ? reply(new Uint8Array(0), { status: 500 }) : reply("front")));
  const detail = { collection: pack, description: "", coverUri: null,
    items: [card("a", "SR001", "gold"), card("b", "R001", "grey", "レア")] };
  const stats = await downloader(http, detail).downloadCollections([pack], root, silent);
  const packFolder = await folderAt(root, "Artist", "Pack");
  assertTrue((await packFolder.fileSize("SR001.jpg")) > 0);
  assertEqual(await packFolder.subfolder("卡背", false), null);
  assertEqual(stats.failed, 2); // missing cover link + back grouping
});

test("writing an existing file replaces it", async () => {
  const root = new MemoryFolder();
  await root.write("backs.json", "one");
  await root.write("backs.json", "two");
  assertEqual(await root.readText("backs.json"), "two");
  assertEqual(names(root), ["backs.json"]);
});

test("unsupported image type fails after retries", async () => {
  const root = new MemoryFolder();
  const http = new FakeFetch(() => reply("<html>", { mime: "text/html" }));
  await assertRejects(downloader(http).downloadImage("https://example.org/card", root, "Card"), (e) => {
    assertTrue(e instanceof DownloadError);
    assertEqual(e.message, "图片服务器返回了不支持的格式：text/html");
  });
  assertEqual(http.requests.length, 3);
  assertEqual(names(root), []);
});

test("signed originals are fetched through ImageKit", async () => {
  const root = new MemoryFolder();
  const http = new FakeFetch(() => reply("png", { mime: "image/png" }));
  const signed = "https://storage.googleapis.com/utoniq.appspot.com/artists/A/items/I/front.png?GoogleAccessId=x&Signature=y";
  await downloader(http).downloadImage(signed, root, "SR001");
  assertEqual(http.urls(), ["https://ik.imagekit.io/utoniq/artists/A/items/I/front.png?tr=orig-true"]);
  assertEqual(names(root), ["SR001.png"]);
});

test("cancelling stops the download", async () => {
  const root = new MemoryFolder();
  const controller = new AbortController();
  const detail = { collection: pack, description: "", coverUri: "https://example.org/cover", items: [card("a", "SR001", "gold")] };
  const http = new FakeFetch(() => {
    controller.abort();
    return reply("cover");
  });
  await assertRejects(downloader(http, detail).downloadCollections([pack], root, silent, { signal: controller.signal }),
    (e) => assertEqual(e.name, "AbortError"));
  assertEqual(http.requests.length, 1);
});

test("each pack is handed over when complete", async () => {
  const root = new MemoryFolder();
  const finished = [];
  const detail = { collection: pack, description: "Intro", coverUri: "https://example.org/cover", items: [card("a", "SR001", "gold")] };
  await downloader(network(), detail).downloadCollections([pack], root, silent, {
    afterPack: async (collection) => {
      finished.push([collection.id, [...root.files()].map(([path]) => path)]);
      root.clear();
    },
  });
  assertEqual(finished, [["pack-id", ["Artist/Pack/description.txt", "Artist/Pack/cover.jpg", "Artist/Pack/SR001.jpg",
    "Artist/Pack/卡背/back-SR.jpg", "Artist/Pack/卡背/backs.json"]]]);
  assertTrue(root.isEmpty());
});

test("MD5 matches known digests", () => {
  const encode = (value) => new TextEncoder().encode(value);
  assertEqual(md5(encode("")), "d41d8cd98f00b204e9800998ecf8427e");
  assertEqual(md5(encode("abc")), "900150983cd24fb0d6963f7d28e17f72");
  assertEqual(md5(encode("The quick brown fox jumps over the lazy dog")), "9e107d9d372bb6826bd81d3542a419d6");
  assertEqual(md5(encode("1234567890".repeat(8))), "57edf4a22be3c955ac49da2e2107b67a");
  assertEqual(md5(new Uint8Array(55)), "c9ea3314b91c9fd4e38f9432064fd1f2");
  assertEqual(md5(new Uint8Array(56)), "e3c4dd21a9171fd39d208efa09bf7883");
});

test("ZIP archives hold the folder layout", async () => {
  assertEqual(crc32(new TextEncoder().encode("123456789")), 0xcbf43926);
  const root = new MemoryFolder();
  const pack = await root.subfolder("ペイトン尚未", true);
  const folder = await pack.subfolder("[250101]Pack", true);
  await folder.write("description.txt", "介绍");
  await folder.write("SR001.png", new Uint8Array([137, 80, 78, 71, 0, 255]));
  const entries = readZip(await root.toZip().arrayBuffer());
  assertEqual(entries.map((entry) => entry.path), ["ペイトン尚未/[250101]Pack/description.txt", "ペイトン尚未/[250101]Pack/SR001.png"]);
  assertEqual(decode(entries[0].bytes), "介绍");
  assertEqual([...entries[1].bytes], [137, 80, 78, 71, 0, 255]);
  assertEqual(readZip(await new ZipWriter().blob().arrayBuffer()), []);
});
