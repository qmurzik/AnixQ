import SwiftUI

/// The existing settings entry stays the same; migration is explicit, and the
/// legacy screen is read/write only until the user registers an AnixQ ID profile.
struct DeviceSyncView: View {
    @ObservedObject private var account = AnixQID.shared
    @ObservedObject private var old = GistSync.shared
    @EnvironmentObject private var library: LibraryStore
    @State private var origin = AnixQID.shared.serverOrigin ?? ""
    @State private var username = ""
    @State private var password = ""
    @State private var recoverCode = ""
    @State private var mode = "login"
    @State private var includeGist = GistSync.shared.isOn
    @State private var acceptMigration = false
    @State private var showError: String?
    @State private var confirmLogout = false

    var body: some View {
        Form {
            Section {
                Label("AnixQ ID", systemImage: "person.crop.circle.badge.checkmark").font(.title3.weight(.semibold))
                    .foregroundStyle(Theme.accent)
                Text("Один аккаунт для истории просмотра, закладок, настроек, телевизоров и пультов. Данные обновляются между устройствами через сервер AnixQ.")
                    .font(.subheadline).foregroundStyle(.secondary)
            }
            if account.signedIn {
                Section("Ваш аккаунт") {
                    LabeledContent("Имя", value: account.username ?? "—")
                    LabeledContent("Состояние", value: account.status)
                    if let date = account.lastSync { LabeledContent("Последняя синхронизация", value: date.formatted(date: .omitted, time: .standard)) }
                    Button { Task { await account.sync() } } label: {
                        HStack {
                            Label("Синхронизировать сейчас", systemImage: "arrow.clockwise")
                            Spacer()
                            if account.busy { ProgressView() }
                        }
                    }.disabled(account.busy)
                    if account.connected {
                        Label("Мгновенная синхронизация активна", systemImage: "checkmark.circle.fill")
                            .foregroundStyle(.green)
                    }
                }
                Section("Связанные сервисы") {
                    ForEach(account.providers) { provider in
                        let name = provider.id == "animelib" ? "AnimeLib" : (provider.id == "shikimori" ? "Shikimori" : "YummyAnime")
                        LabeledContent(name, value: provider.localConnected ? "Подключён здесь" :
                            (provider.reauthRequired || provider.configured ? "Нужен вход здесь" : "Не подключён"))
                    }
                    Button("Проверить привязки") { Task { await account.refreshProviders(force: true) } }
                    Text("Войдите в нужный сервис в настройках аккаунтов. Пароли и сессии хранятся на устройствах; для нового устройства может потребоваться отдельный вход. YummyAnime пока доступен только в Android-версии.")
                        .font(.caption).foregroundStyle(.secondary)
                }
                Section("Устройства") {
                    NavigationLink { AccountPairView() } label: { Label("Подключить ТВ или ПК", systemImage: "tv.badge.wifi") }
                    Button { RemoteTV.shared.showRemote = true } label: { Label("Пульт", systemImage: "appletvremote.gen4") }
                    ForEach(account.devices) { device in
                        Label(device.name, systemImage: device.role == "tv" ? "tv" : (device.role == "desktop" ? "desktopcomputer" : "iphone"))
                    }
                    if account.devices.isEmpty {
                        Text("Другие подключённые устройства появятся здесь.").font(.footnote).foregroundStyle(.secondary)
                    }
                }
                Section {
                    Button("Выйти из AnixQ ID", role: .destructive) { confirmLogout = true }
                        .disabled(account.busy)
                } footer: {
                    Text("История и старые данные GitHub/iCloud останутся на устройстве; прежняя синхронизация не запустится автоматически.")
                }
            } else {
                Section("Вход") {
                    if let configured = AnixQID.configuredOrigin {
                        LabeledContent("Сервер", value: configured)
                    } else {
                        TextField("https://…", text: $origin).keyboardType(.URL).textInputAutocapitalization(.never).autocorrectionDisabled()
                        Text("Тестовая сборка. Укажите только проверенный HTTPS-адрес AnixQ.")
                            .font(.caption).foregroundStyle(.secondary)
                    }
                    Picker("Действие", selection: $mode) {
                        Text("Вход").tag("login")
                        Text("Регистрация").tag("register")
                        Text("Восстановление").tag("recover")
                    }
                    TextField("Имя пользователя", text: $username).textContentType(.username)
                        .textInputAutocapitalization(.never).autocorrectionDisabled()
                    SecureField(mode == "login" ? "Пароль" : "Новый пароль (от 12 символов)", text: $password)
                        .textContentType(mode == "login" ? .password : .newPassword)
                    if mode == "recover" { SecureField("Код восстановления", text: $recoverCode).autocorrectionDisabled() }
                }
                Section("Переход со старой системы") {
                    if old.isOn && !account.usingID {
                        Toggle("Прочитать и перенести историю GitHub Gist", isOn: $includeGist)
                    }
                    Toggle("Согласен объединить локальную историю и настройки с этим аккаунтом", isOn: $acceptMigration)
                    Text("Оригинальный GitHub Gist не удаляется. Успешный перенос проверяется сервером; при ошибке привычный способ синхронизации остаётся. Привязки AnimeLib и Shikimori остаются отдельными, их пароли и сессии не передаются.")
                        .font(.caption).foregroundStyle(.secondary)
                    Button {
                        let endpoint = AnixQID.configuredOrigin ?? origin
                        Task {
                            do {
                                try await account.authenticate(origin: endpoint, username: username, password: password,
                                    mode: mode, recovery: recoverCode, importGist: includeGist && !account.usingID, library: library)
                                password = ""; recoverCode = ""; showError = nil
                            } catch { showError = error.localizedDescription }
                        }
                    } label: {
                        HStack { Text(mode == "register" ? "Создать аккаунт и перенести данные" : "Подключить AnixQ ID"); Spacer(); if account.busy { ProgressView() } }
                    }.disabled(account.busy || !acceptMigration || username.isEmpty || password.isEmpty || IDHTTP.origin(AnixQID.configuredOrigin ?? origin) == nil)
                }
                if !account.usingID {
                    Section("Прежняя система") {
                        NavigationLink { LegacyDeviceSyncView() } label: { Label("GitHub Gist (до перехода)", systemImage: "archivebox") }
                    }
                }
            }
            if let code = account.recoveryCode {
                Section("Сохраните код восстановления") {
                    Text("Без него восстановление при потере пароля невозможно. Не отправляйте его другим.")
                        .font(.caption).foregroundStyle(.secondary)
                    Text(code).font(.system(.footnote, design: .monospaced)).textSelection(.enabled)
                    Button("Скопировать код") { UIPasteboard.general.string = code }
                    Button("Я сохранил код") { account.recoveryCode = nil }
                }
            }
            if let error = showError {
                Section { Text(error).foregroundStyle(.red).font(.footnote) }
            }
        }
        .styledList()
        .navigationTitle("Синхронизация")
        .onAppear { if account.signedIn { account.start(library: library) } }
        .confirmationDialog("Выйти из аккаунта AnixQ?", isPresented: $confirmLogout, titleVisibility: .visible) {
            Button("Выйти", role: .destructive) {
                Task { do { try await account.logout() } catch { showError = error.localizedDescription } }
            }
            Button("Отмена", role: .cancel) {}
        }
    }
}

struct AccountPairView: View {
    let initialCode: String
    init(initialCode: String = "") { self.initialCode = initialCode }
    @ObservedObject private var account = AnixQID.shared
    @State private var code = ""
    @State private var checkedCode: String?
    @State private var device: String?
    @State private var role: String?
    @State private var busy = false
    @State private var message: String?
    @State private var done = false

    var body: some View {
        Form {
            Section {
                Label("Подключить устройство", systemImage: "tv.badge.wifi").font(.headline)
                Text("На телевизоре или компьютере откройте вход по AnixQ ID. Введите показанный код здесь. Перед подтверждением сверьте имя устройства.")
                    .font(.subheadline).foregroundStyle(.secondary)
            }
            Section {
                TextField("Код подключения", text: $code)
                    .font(.system(.title3, design: .monospaced)).textInputAutocapitalization(.characters).autocorrectionDisabled()
                    .onChange(of: code) { _ in checkedCode = nil; device = nil; role = nil; done = false }
                Button("Проверить код") {
                    let input = code.trimmingCharacters(in: .whitespacesAndNewlines).uppercased()
                    busy = true; message = nil
                    Task {
                        defer { busy = false }
                        do {
                            let result = try await account.inspectPair(input)
                            if input == code.trimmingCharacters(in: .whitespacesAndNewlines).uppercased() {
                                checkedCode = input; device = result.0; role = result.1
                            }
                        } catch { message = error.localizedDescription }
                    }
                }.disabled(busy || code.isEmpty || !account.signedIn || done)
            }
            if let checkedCode, let device, let role {
                Section("Подтверждение") {
                    LabeledContent("Устройство", value: device)
                    LabeledContent("Тип", value: role == "tv" ? "Телевизор" : role == "desktop" ? "Компьютер" : "Другое")
                    Button("Разрешить подключение") {
                        busy = true; message = nil
                        Task {
                            defer { busy = false }
                            do {
                                try await account.confirmPair(checkedCode)
                                done = true; message = "Подключение подтверждено."
                            } catch { message = error.localizedDescription }
                        }
                    }.disabled(busy || done)
                    Text("Подтверждайте только своё устройство: оно получит доступ к истории AnixQ. Входы в сторонние сервисы не передаются.")
                        .font(.caption).foregroundStyle(.secondary)
                }
            }
            if let message { Section { Text(message).font(.footnote) } }
        }
        .styledList()
        .navigationTitle("Подключение")
        .onAppear { if code.isEmpty { code = initialCode } }
    }
}
