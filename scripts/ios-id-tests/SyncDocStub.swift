import Foundation

// Minimal representation of the existing iOS Codable model, allowing the
// protocol merge to be tested with swiftc without a device / SwiftUI.
enum IDError: Error { case badResponse }
struct SyncDoc: Codable {
    struct Watched: Codable { var eps: [String]; var at: Double }
    struct Prefs: Codable { var dubs: [String]; var at: Double }
    struct Prog: Codable { var pos: Double; var dur: Double; var at: Double; var title: Int? }
    struct Bookmark: Codable { var title: Int?; var status: Int?; var at: Double }
    struct Title: Codable { var id: Int; var slugURL: String }
    struct Remote: Codable { var channel: String; var key: String; var at: Double }
    var v = 1
    var device = ""
    var updated: Double = 0
    var titles: [String: Title] = [:]
    var watched: [String: Watched] = [:]
    var progress: [String: Prog] = [:]
    var bookmarks: [String: Bookmark] = [:]
    var prefs: Prefs?
    var remote: Remote?
    var hidden: [String: Double]?
}
