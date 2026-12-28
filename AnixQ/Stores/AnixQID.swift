import SwiftUI
import Foundation
import Security

// Keep account sessions exclusively in the device's Keychain. Do not use
// SecureStore's legacy UserDefaults fallback (some re-signed builds lack the entitlement).
private enum IDKeychain {
    private static let query: [String: Any] = [
        kSecClass as String: kSecClassGenericPassword,
        kSecAttrService as String: "ru.qmods.anixq.id",
        kSecAttrAccount as String: "local-profile.main"
    ]
    static func load() -> IDSession? {
        var q = query
        q[kSecReturnData as String] = true
        q[kSecMatchLimit as String] = kSecMatchLimitOne
        var result: AnyObject?
        guard SecItemCopyMatching(q as CFDictionary, &result) == errSecSuccess,
              let data = result as? Data,
              let session = try? JSONDecoder().decode(IDSession.self, from: data),
              IDHTTP.origin(session.origin) != nil else { return nil }
        return session
    }
    static func save(_ session: IDSession) throws {
        let data = try JSONEncoder().encode(session)
        let attrs: [String: Any] = [kSecValueData as String: data,
            kSecAttrAccessible as String: kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly]
        var status = SecItemUpdate(query as CFDictionary, attrs as CFDictionary)
        if status == errSecItemNotFound {
            var q = query
            q.merge(attrs) { $1 }
            status = SecItemAdd(q as CFDictionary, nil)
        }
        guard status == errSecSuccess else { throw IDError.keychain }
    }
    static func proveWritable() throws {
        var q = query
        q[kSecAttrAccount as String] = "migration-check-" + UUID().uuidString
        q[kSecValueData as String] = Data("check".utf8)
        q[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        guard SecItemAdd(q as CFDictionary, nil) == errSecSuccess else { throw IDError.keychain }
        q.removeValue(forKey: kSecValueData as String)
        q.removeValue(forKey: kSecAttrAccessible as String)
        guard SecItemDelete(q as CFDictionary) == errSecSuccess else { throw IDError.keychain }
    }
    static func clear() throws {
        let status = SecItemDelete(query as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw IDError.keychain }
    }
}

private struct IDSession: Codable, Equatable {
    let origin: String
    let token: String
    let accountID: String
    let sessionID: String
    let username: String
    let expires: Int
}

enum IDError: LocalizedError {
    case badEndpoint, badResponse, keychain, otherProfile, migrationConflict, requiresLogin
    case http(Int)
    var errorDescription: String? {
        switch self {
        case .badEndpoint: return "Нужен проверенный HTTPS-адрес сервера AnixQ."
        case .badResponse: return "Сервер вернул неизвестный формат данных."
        case .keychain: return "Не удалось безопасно сохранить вход в Связке ключей iOS."
        case .otherProfile: return "Этот локальный профиль связан с другим аккаунтом AnixQ. Его данные не будут отправлены."
        case .migrationConflict: return "Данные менялись на другом устройстве. Повторите синхронизацию."
        case .requiresLogin: return "Войдите в AnixQ ID."
        case .http(401): return "Вход истёк или неверные данные."
        case .http(409): return "Данные уже изменились или имя занято. Попробуйте снова."
        case .http(429): return "Слишком много запросов. Попробуйте позже."
        case .http(let code): return "Сервер AnixQ: HTTP \(code)."
        }
    }
}

// Refuse redirects so login passwords, account sessions and pairing codes cannot
// be forwarded to another host or to plain HTTP.
private final class IDNoRedirects: NSObject, URLSessionTaskDelegate {
    func urlSession(_ session: URLSession, task: URLSessionTask,
                    willPerformHTTPRedirection response: HTTPURLResponse,
                    newRequest request: URLRequest,
                    completionHandler: @escaping (URLRequest?) -> Void) {
        completionHandler(nil)
    }
}

enum IDHTTP {
    private static let delegate = IDNoRedirects()
    static let socketSession: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.urlCache = nil
        config.httpCookieStorage = nil
        config.urlCredentialStorage = nil
        config.timeoutIntervalForRequest = 60
        config.timeoutIntervalForResource = 3600
        return URLSession(configuration: config, delegate: delegate, delegateQueue: nil)
    }()
    static let session: URLSession = {
        let config = URLSessionConfiguration.ephemeral
        config.urlCache = nil
        config.httpCookieStorage = nil
        config.urlCredentialStorage = nil
        config.timeoutIntervalForRequest = 15
        config.timeoutIntervalForResource = 25
        return URLSession(configuration: config, delegate: delegate, delegateQueue: nil)
    }()
    static func origin(_ text: String) -> String? {
        guard var components = URLComponents(string: text.trimmingCharacters(in: .whitespacesAndNewlines)),
              components.scheme?.lowercased() == "https",
              let host = components.host, !host.isEmpty,
              components.user == nil, components.password == nil, components.query == nil,
              components.fragment == nil, components.path.isEmpty || components.path == "/" else { return nil }
        components.scheme = "https"
        components.path = ""
        return components.url?.absoluteString
    }
    static func request(_ origin: String, method: String, path: String, token: String? = nil,
                        body: [String: Any]? = nil) async throws -> [String: Any] {
        guard let base = Self.origin(origin), path.hasPrefix("/v1/"),
              let url = URL(string: base + path) else { throw IDError.badEndpoint }
        var req = URLRequest(url: url)
        req.httpMethod = method
        req.cachePolicy = .reloadIgnoringLocalCacheData
        req.setValue("application/json", forHTTPHeaderField: "Accept")
        if let token { req.setValue("Bearer \(token)", forHTTPHeaderField: "Authorization") }
        if let body {
            req.setValue("application/json", forHTTPHeaderField: "Content-Type")
            req.httpBody = try JSONSerialization.data(withJSONObject: body)
        }
        let (data, response) = try await session.data(for: req)
        guard let code = (response as? HTTPURLResponse)?.statusCode else { throw IDError.badResponse }
        guard (200..<300).contains(code) else { throw IDError.http(code) }
        guard data.count <= 4 * 1024 * 1024,
              let object = try JSONSerialization.jsonObject(with: data) as? [String: Any] else { throw IDError.badResponse }
        return object
    }
}

@MainActor
final class AnixQID: ObservableObject {
    static let shared = AnixQID()
    static let configuredOrigin = IDHTTP.origin(Bundle.main.object(forInfoDictionaryKey: "AnixQIDOrigin") as? String ?? "")
    static let bindingKey = "anixq.id.profileBinding"

    struct Device: Identifiable, Equatable {
        let id: String
        let name: String
        let role: String
    }
    struct ProviderLink: Identifiable, Equatable {
        let id: String
        let configured: Bool
        let localConnected: Bool
        let reauthRequired: Bool
    }
    @Published private(set) var providers: [ProviderLink] = []
    private var providerCheckAt = Date.distantPast
    private var checkingProviders = false
    @Published private(set) var username: String?
    @Published private(set) var status = "Не подключено"
    @Published private(set) var busy = false
    @Published private(set) var connected = false
    @Published private(set) var loginRequired = false
    @Published private(set) var devices: [Device] = []
    @Published var remoteTarget: String?
    @Published private(set) var lastSync: Date?
    // Only displayed after account creation / recovery, never stored in defaults.
    @Published var recoveryCode: String?
    private var credential = IDKeychain.load()
    private weak var library: LibraryStore?
    private var timer: Timer?
    private var pushTask: Task<Void, Never>?
    private var liveTask: Task<Void, Never>?
    private var socket: URLSessionWebSocketTask?
    private var liveWanted = false
    private var generation = UUID()
    private var dirty = false
    private var migrating = false
    private var applying = false
    private var settingsObserver: NSObjectProtocol?
    private var settingSignature = Data()
    private var settingsAt: Double {
        get { UserDefaults.standard.double(forKey: "anixq.id.settingsAt") }
        set { UserDefaults.standard.set(newValue, forKey: "anixq.id.settingsAt") }
    }

    init() {
        username = credential?.username
        loginRequired = credential.map { Double($0.expires) <= Date().timeIntervalSince1970 } ?? false
        if let credential {
            status = loginRequired ? "Войдите снова" : "Подключено"
            UserDefaults.standard.set(credential.origin + "#" + credential.accountID, forKey: Self.bindingKey)
            if !loginRequired { UserDefaults.standard.set(credential.accountID, forKey: "anixq.id.bleAccountID") }
            else { UserDefaults.standard.removeObject(forKey: "anixq.id.bleAccountID") }
        }
    }
    var usingID: Bool { migrating || credential != nil || UserDefaults.standard.string(forKey: Self.bindingKey) != nil }
    var signedIn: Bool { credential != nil && !loginRequired }
    var serverOrigin: String? { credential?.origin ?? Self.configuredOrigin }
    var remoteDevices: [Device] { devices.filter { $0.role == "tv" || $0.role == "desktop" } }

    func start(library: LibraryStore) {
        self.library = library
        guard signedIn, !migrating else { return }
        liveWanted = true
        if timer == nil {
            timer = Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { [weak self] _ in
                Task { @MainActor in await self?.sync() }
            }
        }
        if settingsObserver == nil {
            settingSignature = settingsSignature(settingsValues())
            settingsObserver = NotificationCenter.default.addObserver(forName: UserDefaults.didChangeNotification,
                object: nil, queue: .main) { [weak self] _ in
                    Task { @MainActor in self?.settingsChanged() }
                }
        }
        connectLive()
        Task { await sync() }
        Task { await refreshProviders() }
    }
    func stopLive() {
        liveWanted = false
        liveTask?.cancel()
        liveTask = nil
        socket?.cancel(with: .goingAway, reason: nil)
        socket = nil
        connected = false
        devices = []
        RemoteTV.shared.updateIDConnection(false)
    }
    func changed() {
        guard signedIn, !applying, !migrating else { return }
        dirty = true
        guard pushTask == nil else { return }
        pushTask = Task { [weak self] in
            try? await Task.sleep(nanoseconds: 700_000_000)
            guard let self, !Task.isCancelled else { return }
            self.pushTask = nil
            await self.sync()
        }
    }
    func flush() {
        guard signedIn, !migrating else { return }
        pushTask?.cancel(); pushTask = nil
        var bg = UIBackgroundTaskIdentifier.invalid
        bg = UIApplication.shared.beginBackgroundTask(withName: "anixq.id.sync") {
            if bg != .invalid { UIApplication.shared.endBackgroundTask(bg); bg = .invalid }
        }
        Task {
            for _ in 0..<15 where busy { try? await Task.sleep(nanoseconds: 200_000_000) }
            await sync()
            if bg != .invalid { UIApplication.shared.endBackgroundTask(bg); bg = .invalid }
        }
    }
    private func settingsValues() -> [String: Any] {
        var out: [String: Any] = [:]
        for key in CloudSync.settingKeys {
            if let value = UserDefaults.standard.object(forKey: key),
               value is String || value is NSNumber || value is [String] { out[key] = value }
        }
        return out
    }
    private func settingsSignature(_ values: [String: Any]) -> Data {
        (try? JSONSerialization.data(withJSONObject: values, options: [.sortedKeys])) ?? Data()
    }
    private func settingsChanged() {
        guard !applying, signedIn else { return }
        let signature = settingsSignature(settingsValues())
        guard signature != settingSignature else { return }
        settingSignature = signature
        settingsAt = Date().timeIntervalSince1970
        changed()
    }
    private func localDocument(_ library: LibraryStore) throws -> IDDocument.Object {
        var doc = try IDDocument.encode(library.exportSync())
        var prefs = doc["prefs"] as? IDDocument.Object ?? [:]
        prefs["iosSettings"] = ["at": settingsAt, "values": settingsValues()]
        doc["prefs"] = prefs
        return doc
    }
    private func apply(_ doc: IDDocument.Object, library: LibraryStore) throws {
        let decoded = try IDDocument.decode(doc)
        applying = true
        defer { applying = false }
        library.importSync(decoded)
        if let prefs = doc["prefs"] as? IDDocument.Object,
           let settings = prefs["iosSettings"] as? IDDocument.Object,
           IDDocument.stamp(settings) > settingsAt,
           let values = settings["values"] as? IDDocument.Object {
            for key in CloudSync.settingKeys where values[key] != nil {
                if let value = values[key], value is String || value is NSNumber || value is [String] {
                    UserDefaults.standard.set(value, forKey: key)
                }
            }
            settingsAt = IDDocument.stamp(settings)
            settingSignature = settingsSignature(settingsValues())
            Theme.configureAppearance()
        }
    }

    // Explicit opt-in: read the old Gist without altering it, merge local data,
    // and commit the resulting document to the account before toggling transports.
    // Do not silently join a different account with this device's bound library.
    func authenticate(origin: String, username: String, password: String, mode: String,
                      recovery: String? = nil, importGist: Bool, library: LibraryStore) async throws {
        guard !migrating, !busy else { throw IDError.migrationConflict }
        guard let origin = IDHTTP.origin(origin) else { throw IDError.badEndpoint }
        migrating = true
        busy = true
        defer { migrating = false; busy = false }
        self.library = library
        var request: [String: Any] = ["username": username, "password": password, "device": UIDevice.current.name]
        if mode == "recover" { request["recovery_code"] = recovery ?? "" }
        guard ["register", "login", "recover"].contains(mode) else { throw IDError.badResponse }
        let response = try await IDHTTP.request(origin, method: "POST", path: "/v1/" + mode, body: request)
        guard let token = response["session"] as? String, let sid = response["session_id"] as? String,
              let account = response["account_id"] as? String, let name = response["username"] as? String,
              let expiry = response["expires"] as? Int else { throw IDError.badResponse }
        let new = IDSession(origin: origin, token: token, accountID: account, sessionID: sid, username: name, expires: expiry)
        if let recoveryCode = response["recovery_code"] as? String { self.recoveryCode = recoveryCode }
        // The account may already exist if a prior registration succeeded but migration failed.
        // Keep recovery code accessible for this foreground session even when migration is retried.
        let binding = origin + "#" + account
        if let oldBinding = UserDefaults.standard.string(forKey: Self.bindingKey), oldBinding != binding {
            _ = try? await IDHTTP.request(origin, method: "POST", path: "/v1/logout", token: token)
            throw IDError.otherProfile
        }
        do {
            try IDKeychain.proveWritable()
            var legacy: IDDocument.Object?
            if importGist && GistSync.shared.isOn { legacy = try await GistSync.shared.readLegacyForMigration() }
            if UserDefaults.standard.string(forKey: Self.bindingKey) == nil,
               let cloud = try CloudSync.shared.readLegacyForMigration() {
                legacy = IDDocument.merge(remote: cloud, local: legacy ?? ["v": 1])
            }
            // The previous app mirrored settings to iCloud. Keep their original timestamps
            // so a stale iPhone cannot overwrite newer settings on a second device.
            if settingsAt == 0 {
                settingsAt = UserDefaults.standard.double(forKey: "icloud.settingsDate")
                if settingsAt == 0 { settingsAt = 1 }
            }
            let merged = try await mergeAndCommit(new, library: library, legacy: legacy)
            // Only now activate the new transport. A crash/failure before this point
            // leaves the original credentials and sync path untouched.
            try IDKeychain.save(new)
            try apply(merged, library: library)
            credential = new
            generation = UUID()
            UserDefaults.standard.set(binding, forKey: Self.bindingKey)
            UserDefaults.standard.set(new.accountID, forKey: "anixq.id.bleAccountID")
            username = name; loginRequired = false; status = "Синхронизировано"; lastSync = Date()
            GistSync.shared.stop()
            RemoteTV.shared.switchToID()
            // The deferred flags clear before the next main-actor job.
            Task { [weak self] in self?.start(library: library) }
        } catch {
            _ = try? await IDHTTP.request(origin, method: "POST", path: "/v1/logout", token: token)
            throw error
        }
    }

    private func mergeAndCommit(_ session: IDSession, library: LibraryStore,
                                legacy: IDDocument.Object? = nil) async throws -> IDDocument.Object {
        for _ in 0..<5 {
            let remote = try await IDHTTP.request(session.origin, method: "GET", path: "/v1/library", token: session.token)
            guard let revision = remote["revision"] as? Int, let doc = remote["document"] as? IDDocument.Object,
                  (doc["v"] as? Int) == 1 else { throw IDError.badResponse }
            var local = try localDocument(library)
            if let legacy { local = IDDocument.merge(remote: legacy, local: local) }
            let merged = IDDocument.merge(remote: doc, local: local)
            // Decode before upload so a malformed/incompatible remote document does not
            // replace legacy state. New local changes are included in subsequent attempts.
            _ = try IDDocument.decode(merged)
            if IDDocument.equal(IDDocument.clean(doc), merged) && revision > 0 { return merged }
            do {
                _ = try await IDHTTP.request(session.origin, method: "PUT", path: "/v1/library", token: session.token,
                    body: ["revision": revision, "document": merged])
                return merged
            } catch IDError.http(409) { continue }
        }
        throw IDError.migrationConflict
    }
    func sync() async {
        guard signedIn, !migrating, !busy, let library, let session = credential else { return }
        busy = true; dirty = false
        let ticket = generation
        defer { busy = false; if dirty && ticket == generation { changed() } }
        do {
            let merged = try await mergeAndCommit(session, library: library)
            guard ticket == generation else { return }
            try apply(merged, library: library)
            lastSync = Date(); status = "Синхронизировано"
        } catch {
            guard ticket == generation else { return }
            if case IDError.http(401) = error {
                loginRequired = true
                UserDefaults.standard.removeObject(forKey: "anixq.id.bleAccountID")
                status = "Войдите снова"
                stopLive()
            } else {
                // Retry at the regular 60-second timer, not in a tight offline loop.
                dirty = false
                status = "Нет связи с AnixQ"
            }
        }
    }
    func pullFresh() async {
        guard signedIn else { return }
        await sync()
    }
    func logout() async throws {
        guard !busy, let session = credential else { throw IDError.requiresLogin }
        // Keep the old profile binding, library and Gist; logout doesn't mix another
        // user's history into them or reactivate the old background transports.
        do { _ = try await IDHTTP.request(session.origin, method: "POST", path: "/v1/logout", token: session.token) }
        catch IDError.http(401) {}
        try IDKeychain.clear()
        generation = UUID(); credential = nil; username = nil; loginRequired = false
        UserDefaults.standard.removeObject(forKey: "anixq.id.bleAccountID")
        timer?.invalidate(); timer = nil; pushTask?.cancel(); pushTask = nil
        stopLive()
        providers = []; providerCheckAt = .distantPast
        WatchRoom.shared.leave()
        status = "Вы вышли из аккаунта"
    }

    // Provider accounts stay on their provider's authorized local transport.
    // Only a boolean verified by the local client is sent to AnixQ ID.
    private func readProviders(_ credential: IDSession) async throws -> [ProviderLink] {
        let r = try await IDHTTP.request(credential.origin, method: "GET", path: "/v1/providers", token: credential.token)
        return (r["providers"] as? [[String: Any]] ?? []).compactMap {
            guard let id = $0["provider"] as? String else { return nil }
            return ProviderLink(id: id, configured: $0["configured"] as? Bool ?? false,
                localConnected: $0["local_connected"] as? Bool ?? false,
                reauthRequired: $0["reauth_required"] as? Bool ?? false)
        }
    }
    func refreshProviders(force: Bool = false) async {
        guard signedIn, let c = credential, !checkingProviders,
              force || Date().timeIntervalSince(providerCheckAt) > 600 else { return }
        checkingProviders = true
        defer { checkingProviders = false }
        guard let links = try? await readProviders(c), credential == c else { return }
        providers = links
        providerCheckAt = Date()
        for provider in ["animelib", "shikimori"] {
            var verified: Bool?
            do {
                if provider == "animelib" {
                    if !LibSession.isLoggedIn { verified = false }
                    else if let json = try await LibAPI.request("/auth/me", fresh: true) as? JSON,
                            let profile = json.obj("data"), profile.int("id") != nil { verified = true }
                } else {
                    if !ShikiSession.isLoggedIn { verified = false }
                    else if let user = try await ShikiAPI.request("/api/users/whoami") as? JSON, user.int("id") != nil { verified = true }
                }
            } catch LibError.unauthorized { verified = false }
              catch LibError.badStatus(401) { verified = false }
              catch { /* Network failure isn't a logout or evidence that authorization expired. */ }
            guard credential == c, let verified else { continue }
            let previous = links.first { $0.id == provider }
            if verified != (previous?.localConnected ?? false) {
                _ = try? await IDHTTP.request(c.origin, method: "PUT", path: "/v1/providers/" + provider,
                                              token: c.token, body: ["connected": verified])
            }
        }
        if let updated = try? await readProviders(c), credential == c { providers = updated }
    }
    func providerDisconnected(_ provider: String) async {
        guard signedIn, let c = credential, ["animelib", "shikimori"].contains(provider) else { return }
        _ = try? await IDHTTP.request(c.origin, method: "PUT", path: "/v1/providers/" + provider,
                                      token: c.token, body: ["connected": false])
        if let updated = try? await readProviders(c), credential == c { providers = updated }
    }

    // MARK: Authenticated real-time relay
    func connectLive() {
        guard liveWanted, signedIn, liveTask == nil, let session = credential else { return }
        liveTask = Task { [weak self] in
            guard let self else { return }
            while !Task.isCancelled, self.liveWanted, self.credential == session {
                do { try await self.listen(session) } catch {}
                if Task.isCancelled { break }
                self.connected = false; self.devices = []
                RemoteTV.shared.updateIDConnection(false)
                if !self.liveWanted || self.credential != session { break }
                try? await Task.sleep(nanoseconds: 3_000_000_000)
            }
            if !Task.isCancelled { self.liveTask = nil }
        }
    }
    private func listen(_ session: IDSession) async throws {
        guard var components = URLComponents(string: session.origin) else { throw IDError.badEndpoint }
        components.scheme = "wss"; components.path = "/v1/live"
        guard let url = components.url else { throw IDError.badEndpoint }
        let ws = IDHTTP.socketSession.webSocketTask(with: url)
        socket = ws
        let heartbeat = Task {
            while !Task.isCancelled {
                try? await Task.sleep(nanoseconds: 25_000_000_000)
                guard !Task.isCancelled else { break }
                ws.sendPing { error in if error != nil { ws.cancel(with: .goingAway, reason: nil) } }
            }
        }
        defer { heartbeat.cancel(); ws.cancel(with: .goingAway, reason: nil); if socket === ws { socket = nil } }
        ws.maximumMessageSize = 512 * 1024
        ws.resume()
        try await sendFrame(["type": "auth", "session": session.token,
                             "device": UIDevice.current.name, "role": "phone"], on: ws)
        while !Task.isCancelled, liveWanted, credential == session {
            let message = try await ws.receive()
            let data: Data
            switch message { case .string(let text): data = Data(text.utf8); case .data(let value): data = value; @unknown default: continue }
            guard let event = try JSONSerialization.jsonObject(with: data) as? [String: Any],
                  let type = event["type"] as? String else { continue }
            switch type {
            case "ready":
                guard event["session_id"] as? String == session.sessionID,
                      event["account_id"] as? String == session.accountID else { throw IDError.badResponse }
                connected = true
                RemoteTV.shared.updateIDConnection(true)
                try await sendFrame(["type": "devices"], on: ws)
                changed()
            case "library": if connected { changed() }
            case "devices":
                guard connected else { continue }
                let list = (event["devices"] as? [[String: Any]] ?? []).filter { $0["session_id"] as? String != session.sessionID }
                devices = list.compactMap { item in
                    guard let id = item["session_id"] as? String, let name = item["device"] as? String, let role = item["role"] as? String else { return nil }
                    return Device(id: id, name: name, role: role)
                }
                if !remoteDevices.contains(where: { $0.id == remoteTarget }) {
                    remoteTarget = remoteDevices.first?.id
                    RemoteTV.shared.clearIDState()
                }
                if let selected = list.first(where: { $0["session_id"] as? String == remoteTarget }),
                   let state = selected["state"] as? [String: Any] { RemoteTV.shared.receiveIDState(state) }
                RemoteTV.shared.updateIDConnection(true)
            case "remote-state":
                if connected, event["from"] as? String == remoteTarget, let state = event["state"] as? [String: Any] {
                    RemoteTV.shared.receiveIDState(state)
                }
            default: continue
            }
        }
    }
    private func sendFrame(_ object: [String: Any], on ws: URLSessionWebSocketTask) async throws {
        let data = try JSONSerialization.data(withJSONObject: object)
        try await ws.send(.string(String(decoding: data, as: UTF8.self)))
    }
    func sendRemote(_ command: [String: Any]) {
        guard connected, let ws = socket, let target = remoteTarget, remoteDevices.contains(where: { $0.id == target }) else { return }
        Task { try? await sendFrame(["type": "remote-command", "target": target, "command": command], on: ws) }
    }
    func selectRemote(_ target: String) {
        guard remoteDevices.contains(where: { $0.id == target }) else { return }
        remoteTarget = target
        RemoteTV.shared.clearIDState()
        sendRemote(["cmd": "ping", "id": UUID().uuidString, "at": Date().timeIntervalSince1970])
    }
    func roomConnection() -> (origin: String, token: String?)? {
        if signedIn, let c = credential { return (c.origin, c.token) }
        if let origin = Self.configuredOrigin { return (origin, nil) }
        return nil
    }

    func inspectPair(_ code: String) async throws -> (String, String) {
        guard signedIn, let c = credential else { throw IDError.requiresLogin }
        let r = try await IDHTTP.request(c.origin, method: "POST", path: "/v1/pair/inspect",
                                        token: c.token, body: ["user_code": code])
        guard let device = r["device"] as? String, let role = r["role"] as? String else { throw IDError.badResponse }
        return (device, role)
    }
    func confirmPair(_ code: String) async throws {
        guard signedIn, let c = credential else { throw IDError.requiresLogin }
        _ = try await IDHTTP.request(c.origin, method: "POST", path: "/v1/pair/confirm",
                                     token: c.token, body: ["user_code": code])
    }
}
