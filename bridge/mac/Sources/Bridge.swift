import AppKit
import Combine
import ServiceManagement

@MainActor final class Bridge: ObservableObject {
    @Published private(set) var phones: [Device] = []
    @Published private(set) var states: [String: String] = [:]
    @Published private(set) var agentStatus: SMAppService.Status = .notRegistered
    @Published private(set) var omp: Bool?
    @Published private(set) var root: String
    @Published private(set) var vaultLocked = false
    @Published var warning: String?
    @Published private(set) var pairing = false
    @Published private(set) var invitation: Invitation?
    @Published private(set) var claim: Claim?
    @Published private(set) var approving = false
    @Published var allowControl = false

    private let prefs = UserDefaults.standard
    private let agent = SMAppService.agent(plistName: "dev.bivak.bridge.login.plist")
    private var helper: BridgeHelper?
    private var candidate: Device?
    private var expiry: DispatchWorkItem?
    private var recovery: DispatchWorkItem?
    private var delay = 1.0
    private var stopped = false
    private var name = ""
    var show: (() -> Void)?
    var anyOnline: Bool { states.values.contains("online") }

    init() {
        root = UserDefaults.standard.string(forKey: "root") ?? ""
    }

    private var ids: [String] {
        get { prefs.stringArray(forKey: "phones") ?? [] }
        set { prefs.set(newValue, forKey: "phones") }
    }

    func launch() {
        refreshLogin()
        unlock()
        start()
    }

    func unlock() {
        var blocked = false
        phones = ids.compactMap { id in
            do { return try DeviceVault.read(id) } catch {
                blocked = true
                return nil
            }
        }
        vaultLocked = blocked
        if !blocked { warning = nil }
        if helper != nil { configure() }
    }

    func refreshLogin() { agentStatus = agent.status }

    func login(_ on: Bool) {
        if on && !Bundle.main.bundleURL.path.hasPrefix("/Applications/")
            && !Bundle.main.bundleURL.path.hasPrefix(NSHomeDirectory() + "/Applications/")
        {
            warning = tr(
                "Для автозапуска перенесите Bivak Bridge в «Программы» и откройте оттуда.",
                "Move Bivak Bridge to Applications and open it there to enable login launch.")
            return
        }
        warning = nil
        do {
            if on { try agent.register() } else { try agent.unregister() }
        } catch {
            if agent.status != .requiresApproval {
                warning = tr(
                    "Не удалось изменить автозапуск. Проверьте раздел «Объекты входа».",
                    "Could not change login launch. Check Login Items in System Settings.")
            }
        }
        refreshLogin()
    }

    func start() {
        guard !stopped else { return }
        recovery?.cancel()
        helper?.stop()
        states.removeAll()
        omp = nil
        let child = BridgeHelper()
        helper = child
        do {
            try child.run(
                preferred: prefs.string(forKey: "ompDir") ?? "",
                receive: { [weak self, weak child] obj in
                    guard let self, let child, self.helper === child else { return }
                    self.event(obj)
                },
                terminated: { [weak self, weak child] in
                    guard let self, let child, self.helper === child else { return }
                    self.interrupted()
                })
            configure()
        } catch { interrupted() }
    }

    func stop() {
        stopped = true
        recovery?.cancel()
        cancel()
        helper?.stop()
        helper = nil
    }

    private func interrupted() {
        guard !stopped else { return }
        helper?.stop()
        helper = nil
        if pairing { cancel() }
        states.removeAll()
        omp = nil
        warning = tr("Служба остановилась. Перезапускаю…", "The service stopped. Restarting…")
        let task = DispatchWorkItem { [weak self] in self?.start() }
        recovery = task
        DispatchQueue.main.asyncAfter(deadline: .now() + delay, execute: task)
        delay = min(delay * 2, 30)
    }

    private func configure() {
        var all = phones
        if let candidate { all.append(candidate) }
        guard let helper, !stopped else { return }
        if !helper.send(["op": "configure", "root": root, "devices": all.map(\.config)]) { interrupted() }
    }

    private func event(_ obj: [String: Any]) {
        switch obj["event"] as? String {
        case "ready":
            if omp == nil { warning = nil }
            omp = obj["omp"] as? Bool ?? false
            delay = 1
        case "status":
            guard let id = obj["id"] as? String, let s = obj["state"] as? String,
                id == candidate?.id || phones.contains(where: { $0.id == id })
            else { return }
            states[id] = s
        case "qr":
            guard pairing, invitation == nil, !approving else { return }
            guard let code = obj["code"] as? String, let expires = obj["expires"] as? Double,
                let qr = Invitation(code: code, expires: expires)
            else {
                cancel()
                warning = tr(
                    "Не удалось создать QR-код. Попробуйте ещё раз.", "Could not render the QR code. Try again.")
                return
            }
            invitation = qr
            timeout(qr.expires.timeIntervalSinceNow)
        case "claim":
            guard pairing, !approving, claim == nil, let qr = invitation, qr.expires > Date(),
                let pin = obj["pin"] as? String, let key = obj["key"] as? String,
                let label = obj["label"] as? String,
                let request = Claim(label: label, name: name, key: key, pin: pin)
            else { return }
            claim = request
            show?()
        case "paired":
            guard pairing, approving, let d = candidate else { return }
            ids = ids + [d.id]
            phones.append(d)
            candidate = nil
            clear()
        case "error":
            if pairing { cancel() }
            switch obj["reason"] as? String {
            case "expired":
                warning = tr("Время истекло. Создайте новый QR-код.", "Code expired. Create a new QR code.")
            case "config":
                warning = tr("Проверьте доступ к выбранной папке.", "Check access to the selected folder.")
            case "busy": warning = tr("Дождитесь завершения привязки.", "Wait for pairing to finish.")
            case "denied":
                warning = tr("Запрос отклонён. Создайте новый код.", "Request declined. Create a new code.")
            default:
                warning = tr(
                    "Нет связи с сервером. Проверьте подключение и повторите попытку.",
                    "Relay unavailable. Check your connection and try again.")
            }
        default: break
        }
    }

    private func timeout(_ seconds: TimeInterval) {
        expiry?.cancel()
        let task = DispatchWorkItem { [weak self] in
            guard let self, self.pairing else { return }
            self.cancel()
            self.warning = tr("Время истекло. Создайте новый QR-код.", "Code expired. Create a new QR code.")
        }
        expiry = task
        DispatchQueue.main.asyncAfter(deadline: .now() + max(0, seconds), execute: task)
    }

    func pair() {
        guard !pairing, omp == true, !vaultLocked else { return }
        guard phones.count < 64 else {
            warning = tr(
                "Доступ выдан 64 телефонам. Сначала отключите один из них.",
                "Already paired with 64 phones. Revoke one before adding another.")
            return
        }
        name = Claim.safeLabel(Host.current().localizedName ?? "Mac")
        if name.isEmpty { name = "Mac" }
        allowControl = false
        warning = nil
        pairing = true
        timeout(25)
        if helper?.send(["op": "pair", "name": name]) != true { interrupted() }
    }

    func approve() {
        guard !approving, pairing, let request = claim, let qr = invitation,
            qr.expires.timeIntervalSinceNow > 0
        else { return }
        var device = request.device
        device.control = allowControl
        do { try DeviceVault.save(device, fresh: true) } catch {
            cancel()
            warning = tr("Не удалось сохранить ключ в Связке ключей.", "Could not save this key to Keychain.")
            return
        }
        candidate = device
        approving = true
        configure()
        guard pairing, approving else { return }
        if helper?.send(["op": "approve", "pin": request.pin]) != true { interrupted() }
    }

    private func clear() {
        expiry?.cancel()
        invitation = nil
        claim = nil
        pairing = false
        approving = false
        allowControl = false
    }

    func cancel() {
        guard pairing else { return }
        helper?.send(["op": "cancel"])
        if let d = candidate {
            candidate = nil
            states.removeValue(forKey: d.id)
            configure()
            try? DeviceVault.remove(d.id)
        }
        clear()
    }

    func change(_ d: Device) {
        guard let i = phones.firstIndex(where: { $0.id == d.id }) else { return }
        var next = phones[i]
        next.control.toggle()
        do { try DeviceVault.save(next, fresh: false) } catch {
            warning = tr(
                "Связка ключей недоступна. Права не изменены.", "Keychain unavailable. Permissions unchanged.")
            return
        }
        phones[i] = next
        states[d.id] = "connecting"
        configure()
    }

    func revoke(_ d: Device) {
        phones.removeAll { $0.id == d.id }
        ids = ids.filter { $0 != d.id }
        states.removeValue(forKey: d.id)
        configure()
        do { try DeviceVault.remove(d.id) } catch {
            warning = tr(
                "Доступ отозван, но удалить запись из Связки ключей не удалось.",
                "Access revoked. The Keychain item could not be deleted.")
        }
    }

    func chooseFolder() {
        let picker = NSOpenPanel()
        picker.canChooseFiles = false
        picker.canChooseDirectories = true
        picker.prompt = tr("Выбрать", "Choose")
        picker.message = tr(
            "Выберите папку проекта для чатов с телефона.", "Choose a project folder for phone chats.")
        if !root.isEmpty { picker.directoryURL = URL(fileURLWithPath: root) }
        guard picker.runModal() == .OK, let url = picker.url else { return }
        let folder = url.resolvingSymlinksInPath().standardizedFileURL.path
        guard folder != "/", folder != NSHomeDirectory() else {
            warning = tr(
                "Выберите отдельный проект, без доступа ко всей домашней папке.",
                "Choose a project folder instead of the entire home folder.")
            return
        }
        setFolder(folder)
    }

    func setFolder(_ path: String) {
        guard path != root else { return }
        if !root.isEmpty && !phones.isEmpty {
            let alert = NSAlert()
            alert.messageText =
                path.isEmpty ? tr("Отключить папку?", "Remove folder?") : tr("Сменить папку?", "Change folder?")
            alert.informativeText = tr(
                "Сеансы OMP, запущенные через Bridge, остановятся. История сохранится.",
                "OMP sessions started by Bridge will stop. Their history will stay on this Mac.")
            alert.addButton(withTitle: tr("Продолжить", "Continue"))
            alert.addButton(withTitle: tr("Отмена", "Cancel"))
            guard alert.runModal() == .alertFirstButtonReturn else { return }
        }
        warning = nil
        root = path
        prefs.set(path, forKey: "root")
        configure()
    }

    func chooseOMP() {
        guard !pairing else { return }
        let panel = NSOpenPanel()
        panel.canChooseDirectories = false
        panel.showsHiddenFiles = true
        panel.message = tr(
            "Выберите установленный файл omp. Сеансы OMP, запущенные через Bridge, остановятся.",
            "Choose your installed omp executable. Sessions started by Bridge will stop.")
        guard panel.runModal() == .OK, let url = panel.url else { return }
        guard url.lastPathComponent == "omp", !url.path.contains(":"),
            FileManager.default.isExecutableFile(atPath: url.path)
        else {
            warning = tr("Нужен исполняемый файл с именем omp.", "Select an executable named omp.")
            return
        }
        warning = nil
        prefs.set(url.deletingLastPathComponent().path, forKey: "ompDir")
        start()
    }
}
