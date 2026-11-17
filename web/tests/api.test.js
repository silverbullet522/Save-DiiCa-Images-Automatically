import { Api, DownloadError, Sources, originalUrl } from "../js/api.js";
import { FakeFetch, assertEqual, assertRejects, assertTrue, json, noPause, reply, test } from "./harness.js";

const api = (http) => new Api({ fetch: http.fetch, pause: noPause });

const collectionsPage = (id, next) => json(`{"data": {"userCollections": {
  "edges": [{"node": {"id": "${id}", "title": "Pack", "itemCount": 2,
                      "artist": {"id": "artist", "displayName": "Artist"}}}],
  "pageInfo": {"hasNextPage": ${next != null}, "endCursor": ${next != null ? `"${next}"` : "null"}}}}}`);

const queue = (replies) => () => replies.shift();

test("public collection list follows cursor and deduplicates", async () => {
  const http = new FakeFetch(queue([collectionsPage("one", "next"), collectionsPage("two", null)]));
  const result = await api(http).listCollections(Sources.DiiCa);
  assertEqual(new Set(result.map((c) => c.id)), new Set(["one", "two"]));
  assertEqual(http.variables(1).pageInput.cursor, "next");
  assertEqual(http.variables(0).artistId, null);
});

test("repeated cursor stops pagination", async () => {
  const http = new FakeFetch(() => collectionsPage("one", "same"));
  await assertRejects(api(http).listCollections(Sources.DiiCa), (e) => assertTrue(e.message.includes("重复")));
});

test("same artist is sorted by public date, newest first", async () => {
  const node = (id, artist, startedAt) => `{"node": {"id": "${id}", "title": "${id}", "itemCount": 1,
    "artist": {"id": "${artist}", "displayName": "${artist}"}, "startedAt": ${startedAt},
    "thumbnail": {"mediumUri": "https://example.org/${id}"}}}`;
  const http = new FakeFetch(() => json(`{"data": {"userCollections": {"edges": [${node("old", "A", "1000")},
    ${node("undated", "A", "null")}, ${node("other", "B", "4000")}, ${node("new", "A", "3000")}],
    "pageInfo": {"hasNextPage": false, "endCursor": null}}}}`));
  const result = await api(http).listCollections(Sources.DiiCa);
  assertEqual(result.map((c) => c.id), ["new", "old", "undated", "other"]);
  assertEqual(result[0].previewUri, "https://example.org/new");
});

test("retries server errors and explains forbidden", async () => {
  const http = new FakeFetch(queue([reply(new Uint8Array(0), { status: 503 }), collectionsPage("one", null)]));
  assertEqual((await api(http).listCollections(Sources.DiiCa)).length, 1);
  await assertRejects(api(new FakeFetch(() => reply(new Uint8Array(0), { status: 403 }))).listCollections(Sources.DiiCa),
    (e) => assertEqual(e.message, "公开接口要求登录或访问规则已更改。"));
});

test("network failures are reported after three attempts", async () => {
  let calls = 0;
  const http = new FakeFetch(() => {
    calls += 1;
    throw new TypeError("Failed to fetch");
  });
  await assertRejects(api(http).listCollections(Sources.Liella), (e) => {
    assertTrue(e instanceof DownloadError);
    assertTrue(e.message.startsWith("无法连接 Liella 接口："), e.message);
  });
  assertEqual(calls, 3);
});

test("GraphQL errors are shown", async () => {
  const http = new FakeFetch(() => json({ errors: [{ message: "The request could not be completed." }], data: null }));
  await assertRejects(api(http).listCollections(Sources.DiiCa),
    (e) => assertEqual(e.message, "DiiCa 接口错误：The request could not be completed."));
});

test("public cover preview is read in memory", async () => {
  const subject = api(new FakeFetch(() => reply("jpeg bytes")));
  assertEqual(new TextDecoder().decode(await subject.previewBytes("https://example.org/cover")), "jpeg bytes");
  await assertRejects(subject.previewBytes("http://example.org/cover"), (e) => assertTrue(e.message.includes("HTTPS")));
});

test("DiiCa requests identify the app", async () => {
  // Without this header the DiiCa API serves an old 2020-2022 data set.
  const http = new FakeFetch(() => collectionsPage("one", null));
  await api(http).listCollections(Sources.DiiCa);
  await api(http).listCollections(Sources.Liella);
  assertEqual(http.header(0, "x-utoniq-application-key"), "diica");
  assertEqual(http.header(1, "x-utoniq-application-key"), null);
});

test("DiiCa artists come from the official list", async () => {
  let calls = 0;
  const http = new FakeFetch(() => {
    calls += 1;
    if (calls === 1) return json({ data: { organization: { topDisplayArtistIds: ["one", "gone", "one", "two"] } } });
    return json({ data: {
      a0: { id: "one", displayName: "One", avatar: { mediumUri: "https://example.org/1m", uri: "https://example.org/1" } },
      a1: null,
      a2: { id: "two", displayName: "Two", avatar: { uri: "https://example.org/2" } },
    } });
  });
  const artists = await api(http).listArtists(Sources.DiiCa);
  assertEqual(artists.map((a) => a.id), ["one", "two"]);
  assertEqual(artists.map((a) => a.name), ["One", "Two"]);
  assertEqual(artists.map((a) => a.avatarUri), ["https://example.org/1m", "https://example.org/2"]);
  assertEqual(http.requests.length, 2);
  assertTrue([0, 1].every((index) => http.header(index, "x-utoniq-application-key") === "diica"));
  assertTrue(http.requests[0].body.includes("topDisplayArtistIds"));
  const lookup = http.variables(1);
  assertEqual(["a0", "a1", "a2"].map((key) => lookup[key]), ["one", "gone", "two"]);
});

test("single-artist sources skip the official list", async () => {
  const http = new FakeFetch(() => json({ data: { a0: { id: "x", displayName: "Liella!" } } }));
  const artists = await api(http).listArtists(Sources.Liella);
  assertEqual(http.requests.length, 1);
  assertEqual(http.variables(0).a0, Sources.Liella.artistId);
  assertEqual(artists.map((a) => a.name), ["Liella!"]);
});

test("collections can be read for one artist", async () => {
  const http = new FakeFetch(() => collectionsPage("one", null));
  await api(http).listCollections(Sources.DiiCa, "someone");
  assertEqual(http.variables(0).artistId, "someone");
});

const detailPage = (id, cursor) => json(`{"data": {"collection": {
  "id": "pack", "title": "Pack", "artist": {"id": "artist", "displayName": "Artist"},
  "description": "Description", "thumbnail": {"uri": "https://example.org/cover"}, "itemCount": 2,
  "collectionItems": {
    "edges": [{"node": {"id": "${id}", "item": {"id": "${id}", "title": "${id}",
      "thumbnail": {"front": {"uri": "https://example.org/${id}"}}}}}],
    "pageInfo": {"hasNextPage": ${cursor != null}, "endCursor": ${cursor != null ? `"${cursor}"` : "null"}}}}}}`);

const liellaPack = (itemCount) => ({ source: Sources.Liella, id: "pack", title: "Pack", artistId: "artist", artist: "Artist", itemCount });

test("detail collects all pages", async () => {
  const http = new FakeFetch(queue([detailPage("one", "next"), detailPage("two", null)]));
  const detail = await api(http).detail(liellaPack(2));
  assertEqual(detail.items.map((i) => i.id), ["one", "two"]);
  assertEqual(detail.description, "Description");
  assertEqual(detail.coverUri, "https://example.org/cover");
  assertEqual(http.variables(1).pageInput.cursor, "next");
});

test("detail page uses 24 items, image variants, type, rarity and back", async () => {
  const http = new FakeFetch(() => json(`{"data": {"collection": {"title": "Pack", "artist": {"id": "a", "displayName": "Artist"},
    "itemCount": 25, "thumbnail": {"uri": "https://example.org/cover"},
    "collectionItems": {"edges": [{"node": {"item": {"id": "one", "title": "SR001",
      "type": "video", "rarity": {"name": "リミテッド"},
      "thumbnail": {"front": {"smallUri": "https://example.org/small", "mediumUri": "https://example.org/medium",
                              "uri": "https://example.org/full"},
                    "back": {"smallUri": "https://example.org/back-s", "mediumUri": "https://example.org/back-m",
                             "uri": "https://example.org/back"}}}}}],
      "pageInfo": {"hasNextPage": true, "endCursor": "next"}}}}}`));
  const subject = api(http);
  const seen = new Set();
  const page = await subject.detailPage(liellaPack(25), null, seen);
  assertEqual(http.variables(0).pageInput.limit, 24);
  assertEqual(page.nextCursor, "next");
  assertEqual(seen, new Set(["next"]));
  const card = page.detail.items[0];
  assertEqual([card.smallUri, card.mediumUri, card.uri], ["https://example.org/small", "https://example.org/medium", "https://example.org/full"]);
  assertEqual([card.kind, card.rarity], ["video", "リミテッド"]);
  assertEqual([card.backSmallUri, card.backMediumUri, card.backUri], ["https://example.org/back-s", "https://example.org/back-m", "https://example.org/back"]);
  await assertRejects(subject.detailPage(liellaPack(25), "next", seen), (e) => assertTrue(e.message.includes("重复")));
});

test("originals are read through ImageKit, unchanged", () => {
  const signed = "https://storage.googleapis.com/utoniq.appspot.com/artists/A/items/I/front_0.32.png?GoogleAccessId=x&Expires=1&Signature=abc%2F";
  assertEqual(originalUrl(signed), "https://ik.imagekit.io/utoniq/artists/A/items/I/front_0.32.png?tr=orig-true");
  assertEqual(originalUrl("https://example.org/card"), "https://example.org/card");
  assertEqual(originalUrl(null), null);
});
