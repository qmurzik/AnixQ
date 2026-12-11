const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const script = fs.readFileSync(path.join(__dirname, "../qml/DesktopState.js"), "utf8");
const { mergeTitles, readSearchHistory, recentQueries, libraryItems, episodeItems } = vm.runInNewContext(
    script.replace(/^\.pragma library\s*/, "") + "\n({mergeTitles, readSearchHistory, recentQueries, libraryItems, episodeItems})"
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
