const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");

const script = fs.readFileSync(path.join(__dirname, "../qml/PlaybackChoices.js"), "utf8");
const { nextCandidate, selectedVoice } = vm.runInNewContext(
    script.replace(/^\.pragma library\s*/, "") + "\n({nextCandidate, selectedVoice})"
);

const aksor = { index: 0, source: "yummy", balancer: "Aksor", dub: "StudioBand" };
const cvh = { index: 1, source: "yummy", balancer: "CVH", dub: "StudioBand" };
const cvhOther = { index: 2, source: "yummy", balancer: "CVH", dub: "AniLibria" };
const shiki = { index: 3, source: "shiki", balancer: "CVH", dub: "StudioBand" };
const choices = [aksor, cvh, cvhOther, shiki];

test("a voice shared by several balancers keeps the selected source and balancer", () => {
    assert.equal(selectedVoice(choices, "yummy", "CVH", "StudioBand"), cvh);
    assert.equal(selectedVoice(choices, "yummy", "CVH", "AniLibria"), cvhOther);
    assert.equal(selectedVoice(choices, "shiki", "CVH", "AniLibria"), shiki);
    assert.equal(selectedVoice(choices, "yummy", "Kodik", "StudioBand"), undefined);
});

test("race respects the remembered balancer and includes an independent catalog", () => {
    assert.equal(nextCandidate(choices, [], cvhOther, "StudioBand", "yummy"), cvhOther);
    assert.equal(nextCandidate(choices, [cvhOther], cvhOther, "StudioBand", "yummy"), shiki);
    assert.equal(nextCandidate(choices, [cvhOther, shiki], cvhOther, "StudioBand", "yummy"), aksor);
    assert.equal(nextCandidate(choices, [cvhOther, shiki, aksor], cvhOther, "StudioBand", "yummy"), cvh);
    assert.equal(nextCandidate(choices, [cvhOther, shiki, aksor, cvh], cvhOther, "StudioBand", "yummy"), null);
});
