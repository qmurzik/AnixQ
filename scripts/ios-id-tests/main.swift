import Foundation

let empty = try IDDocument.decode(["v": 1])
precondition(empty.progress.isEmpty && empty.prefs == nil)

let remote: [String: Any] = [
    "v": 1, "device": "TV", "remote": ["key": "never"],
    "progress": ["3": ["pos": 19, "dur": 100, "at": 2, "playbackSource": "yummy", "authorization": "never"]],
    "watched": ["1": ["eps": ["1"], "at": 2]],
    "bookmarks": ["show": ["title": 1, "status": 12, "at": 2]],
    "hidden": ["8": 20],
    "prefs": ["dubs": ["one"], "at": 4, "player": ["at": 5, "tapSecs": 10]]
]
let local: [String: Any] = [
    "v": 1, "progress": ["3": ["pos": 26, "dur": 100, "at": 3]],
    "watched": ["1": ["eps": ["2"], "at": 3]],
    "bookmarks": ["show": ["at": 5]],
    "hidden": ["8": 10],
    "prefs": ["dubs": ["older"], "at": 2, "iosSettings": ["at": 8, "values": ["appearance": "dark"]]]
]
let merged = IDDocument.merge(remote: remote, local: local)
precondition(merged["remote"] == nil && merged["device"] == nil)
let progress = (merged["progress"] as! [String: [String: Any]])["3"]!
precondition(progress["authorization"] == nil && progress["playbackSource"] as? String == "yummy")
let doc = try IDDocument.decode(merged)
precondition(doc.progress["3"]?.pos == 26)
precondition(doc.watched["1"]?.eps == ["1", "2"])
precondition(doc.bookmarks["show"]?.status == nil)
precondition(doc.hidden?["8"] == 20 && doc.prefs?.dubs == ["one"])
let prefs = merged["prefs"] as! [String: Any]
precondition(prefs["player"] != nil && prefs["iosSettings"] != nil)
precondition(IDDocument.equal(merged, IDDocument.merge(remote: merged, local: local)))
print("iOS ID document contract: PASS")
