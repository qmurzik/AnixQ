import Foundation

// Device documents remain version 1. Merge raw maps to preserve fields that
// another platform knows about (e.g. playbackSource), rather than round-tripping
// the remote document through the more limited iOS Codable model.
enum IDDocument {
    typealias Object = [String: Any]
    static let maps = ["titles", "progress", "watched", "bookmarks", "hidden", "prefs"]
    private static let forbidden = Set(["token", "refreshtoken", "accesstoken", "password", "cookie", "cookies",
                                        "csrf", "authorization", "secret", "clientsecret", "key"])
    private static func scrub(_ value: Any, depth: Int = 0) -> Any {
        if depth > 16 { return NSNull() }
        if let map = value as? Object {
            return map.reduce(into: Object()) { result, pair in
                let normalized = pair.key.lowercased().replacingOccurrences(of: "_", with: "").replacingOccurrences(of: "-", with: "")
                if !forbidden.contains(normalized) { result[pair.key] = scrub(pair.value, depth: depth + 1) }
            }
        }
        if let array = value as? [Any] { return array.map { scrub($0, depth: depth + 1) } }
        return value
    }
    static func clean(_ doc: Object) -> Object {
        var out: Object = ["v": 1]
        for name in maps { out[name] = scrub(doc[name] as? Object ?? [:]) }
        return out
    }
    static func encode(_ doc: SyncDoc) throws -> Object {
        var doc = doc
        doc.remote = nil // Legacy MQTT channel and key must never go to the new server.
        guard let object = try JSONSerialization.jsonObject(with: JSONEncoder().encode(doc)) as? Object else {
            throw IDError.badResponse
        }
        return clean(object)
    }
    static func decode(_ object: Object) throws -> SyncDoc {
        var object = clean(object)
        object["device"] = ""
        object["updated"] = 0
        if let prefs = object["prefs"] as? Object,
           !(prefs["dubs"] is [String]) || !(prefs["at"] is NSNumber) { object.removeValue(forKey: "prefs") }
        return try JSONDecoder().decode(SyncDoc.self, from: JSONSerialization.data(withJSONObject: object))
    }
    static func stamp(_ o: Object) -> Double { (o["at"] as? NSNumber)?.doubleValue ?? 0 }
    static func merge(remote: Object, local: Object) -> Object {
        let remote = clean(remote), local = clean(local)
        var out = remote
        for name in ["titles", "progress", "bookmarks", "watched"] {
            var merged = remote[name] as? Object ?? [:]
            for (key, value) in local[name] as? Object ?? [:] {
                guard let incoming = value as? Object else { continue }
                guard let old = merged[key] as? Object else { merged[key] = incoming; continue }
                switch name {
                case "titles":
                    // Preserve remote metadata and fill missing fields from local.
                    merged[key] = incoming.merging(old) { new, old in old is NSNull ? new : old }
                case "watched":
                    var row = old
                    let eps = Set((old["eps"] as? [String] ?? []) + (incoming["eps"] as? [String] ?? []))
                    row["eps"] = eps.sorted()
                    row["at"] = max(stamp(old), stamp(incoming))
                    merged[key] = row
                default:
                    let newRemoval = name == "bookmarks" && (incoming["status"] == nil || incoming["status"] is NSNull)
                    if stamp(incoming) > stamp(old) || (stamp(incoming) == stamp(old) && newRemoval) {
                        // A null/omitted bookmark status is a removal, never inherit the old status.
                        if name == "bookmarks" { merged[key] = incoming }
                        else { merged[key] = old.merging(incoming) { _, new in new } }
                    }
                }
            }
            out[name] = merged
        }
        var hidden = remote["hidden"] as? Object ?? [:]
        for (key, value) in local["hidden"] as? Object ?? [:] {
            guard let at = (value as? NSNumber)?.doubleValue else { continue }
            if at > ((hidden[key] as? NSNumber)?.doubleValue ?? 0) { hidden[key] = at }
        }
        out["hidden"] = hidden
        var prefs = remote["prefs"] as? Object ?? [:]
        let lp = local["prefs"] as? Object ?? [:]
        if stamp(lp) > stamp(prefs) || prefs["dubs"] == nil {
            if let dubs = lp["dubs"] { prefs["dubs"] = dubs; prefs["at"] = stamp(lp) }
        }
        // Platform-specific settings are separately timestamped.
        for name in ["iosSettings", "player"] {
            if let value = lp[name] as? Object,
               stamp(value) > stamp(prefs[name] as? Object ?? [:]) { prefs[name] = value }
        }
        out["prefs"] = prefs
        return out
    }
    static func equal(_ a: Object, _ b: Object) -> Bool { NSDictionary(dictionary: a).isEqual(NSDictionary(dictionary: b)) }
}

