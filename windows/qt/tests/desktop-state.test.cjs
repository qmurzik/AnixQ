const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const script = fs.readFileSync(path.join(__dirname, "../qml/DesktopState.js"), "utf8");
const { mergeTitles, readSearchHistory, recentQueries, libraryItems, episodeItems, preferredTitles, searchSuggestions, mergeRates, filterShiki, publicTitle, readSession } = vm.runInNewContext(
    script.replace(/^\.pragma library\s*/, "") + "\n({mergeTitles, readSearchHistory, recentQueries, libraryItems, episodeItems, preferredTitles, searchSuggestions, mergeRates, filterShiki, publicTitle, readSession})"
);

test("duplicates across catalogs and within a new page share one canonical title", () => {
    const initial = [{ key: "mal:10", name: "Original" }];
    const incoming = [{ key: "mal:10", name: "Duplicate" }, { key: "yummy:55" }, { key: "yummy:55" }];
    assert.deepEqual(Array.from(mergeTitles(initial, incoming)), [initial[0], incoming[1]]);
    assert.equal(initial.length, 1);
});

test("search history handles damaged settings and removes case-insensitive duplicates", () => {
    assert.equal(readSearchHistory("invalid").length, 0);
    assert.deepEqual(Array.from(readSearchHistory('["Тайтл",42]')), ["Тайтл"]);
    assert.deepEqual(Array.from(recentQueries(["Тайтл", "Другое"], " тайтл ")), ["тайтл", "Другое"]);
    assert.equal(recentQueries(Array.from({ length: 10 }, (_, i) => String(i)), "новый").length, 8);
});

test("library matches localized or original titles and applies the selected status", () => {
    const items = [{ title: { name: "Тёмный город", original: "Dark City" }, status: 22 },
        { title: { name: "Другой город" }, status: 24 }];
    assert.deepEqual(Array.from(libraryItems(items, "темный", 22)), [items[0]]);
    assert.deepEqual(Array.from(libraryItems(items, "dark", 22)), [items[0]]);
    assert.equal(libraryItems(items, "dark", 24).length, 0);
});

test("reversing and hiding watched episodes preserves indices for playback", () => {
    const episodes = [{ number: "1", finished: true }, { number: "2" }, { number: "3" }];
    assert.deepEqual(Array.from(episodeItems(episodes, true, true), row => row.index), [2, 1]);
    assert.deepEqual(Array.from(episodeItems(episodes, false, false), row => row.index), [0, 1, 2]);
});


test("merging a late result replaces a duplicate in its original slot", () => {
    const fallback = { key: "mal:40", source: "yummy" };
    const other = { key: "mal:41", source: "yummy" };
    const preferred = { key: "mal:40", source: "animelib" };
    assert.deepEqual(Array.from(preferredTitles([fallback, other], [preferred], ["animelib", "yummy"])), [preferred, other]);
    assert.deepEqual(Array.from(preferredTitles([preferred], [fallback], ["animelib", "yummy"])), [preferred]);
});

test("episode search matches names and numbers, keeping the playback index", () => {
    const episodes = [{ number: "1", name: "First" }, { number: "2", name: "Тёмный город" }];
    assert.deepEqual(Array.from(episodeItems(episodes, false, true, "темный"), row => row.index), [1]);
    assert.deepEqual(Array.from(episodeItems(episodes, false, true, "1"), row => row.index), [0]);
});

test("search suggestions exclude the current query and are limited to five", () => {
    assert.deepEqual(Array.from(searchSuggestions(["Тёмный город", "Тёмный", "Другой"], "тёмный")), ["Тёмный город"]);
    assert.equal(searchSuggestions(Array.from({ length: 10 }, (_, index) => "season " + index), "season").length, 5);
});

test("library supports both alphabetical and timestamp ordering", () => {
    const a = { title: { name: "Alpha" }, at: 1 };
    const b = { title: { name: "Beta" }, at: 2 };
    assert.deepEqual(Array.from(libraryItems([a,b], "", 0, "title")), [a,b]);
    assert.deepEqual(Array.from(libraryItems([a,b], "", 0, "recent")), [b,a]);
});


test("Shikimori merges a status change into the same title and sorts by progress", () => {
    const initial={title:{key:"shiki:1",name:"One"},status:"planned",watched:0,total:12};
    const updated={...initial,status:"watching",watched:9};
    const other={title:{key:"shiki:2",name:"Two"},status:"watching",watched:3,total:12};
    const rows=mergeRates([initial],[other,updated]);
    assert.deepEqual(Array.from(filterShiki(rows,"watching","","progress")),[updated,other]);
    assert.equal(filterShiki(rows,"planned","").length,0);
});

test("only title links on supported public provider hosts are accepted", () => {
    assert.equal(publicTitle("https://anilib.me/ru/anime/41--name").slug,"41--name");
    assert.equal(publicTitle("https://shikimori.io/animes/z55-title").id,55);
    assert.equal(publicTitle("https://shikimori.io@invalid.example/animes/55"),null);
    assert.equal(publicTitle("file:///C:/test.mp4"),null);
    assert.equal(publicTitle("https://anilib.me/ru/anime/0--wrong"),null);
});

test("previous sessions validate their version, playhead and local video URI", () => {
    assert.equal(readSession('{"version":2,"tab":"home"}'), null);
    assert.equal(readSession('{"version":1,"tab":"unknown"}'), null);
    const saved = readSession('{"version":1,"tab":"catalog","browseY":740,"detailY":-30,"video":{"file":"file:///C:/Anime/test.mp4","position":72}}');
    assert.equal(saved.browseY, 740);
    assert.equal(saved.detailY, 0);
    assert.equal(saved.video.position, 72);
    assert.equal(readSession('{"version":1,"tab":"home","video":{"file":"https://example.test/video"}}').video, null);
});
