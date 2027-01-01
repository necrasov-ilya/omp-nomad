import AppKit
import ServiceManagement
import SwiftUI

// Use the back-deployed property wrapper on macOS 13 and later.
private typealias ViewState<T> = SwiftUI.State<T>

private let pink = Color(red: 1, green: 0.61, blue: 0.74)
private let green = Color(red: 0.41, green: 0.88, blue: 0.68)
private let surface = Color.white.opacity(0.055)
private let subtle = Color.white.opacity(0.62)

private struct Primary: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .font(.system(size: 14, weight: .semibold))
            .foregroundStyle(Color.black.opacity(0.90))
            .frame(maxWidth: .infinity, minHeight: 42)
            .background(pink.opacity(configuration.isPressed ? 0.72 : 1), in: Capsule())
            .scaleEffect(configuration.isPressed ? 0.99 : 1)
    }
}

private struct Plate<Content: View>: View {
    @ViewBuilder let content: () -> Content
    var body: some View {
        VStack(spacing: 0, content: content)
            .background(surface, in: RoundedRectangle(cornerRadius: 19, style: .continuous))
            .overlay(RoundedRectangle(cornerRadius: 19, style: .continuous).strokeBorder(.white.opacity(0.045)))
    }
}

private struct Symbol: View {
    let name: String
    var body: some View {
        Image(systemName: name).font(.system(size: 16, weight: .medium))
            .foregroundStyle(pink).frame(width: 34, height: 34)
            .background(pink.opacity(0.09), in: RoundedRectangle(cornerRadius: 11, style: .continuous))
    }
}

private struct LinkArt: View {
    @Environment(\.accessibilityReduceMotion) var quiet
    @ViewState private var flow = false
    var body: some View {
        HStack(spacing: 9) {
            Image(systemName: "laptopcomputer").font(.system(size: 46, weight: .light))
            HStack(spacing: 5) {
                ForEach(0..<5, id: \.self) { i in
                    RoundedRectangle(cornerRadius: 1).fill(pink)
                        .frame(width: 5, height: 5)
                        .opacity(quiet ? 0.8 : flow ? 1 : 0.22)
                        .animation(
                            quiet
                                ? nil
                                : .easeInOut(duration: 0.85).delay(Double(i) * 0.13)
                                    .repeatForever(autoreverses: true), value: flow)
                }
            }
            Image(systemName: "iphone").font(.system(size: 41, weight: .light)).foregroundStyle(pink)
        }
        .padding(.trailing, 14)
        .frame(maxWidth: .infinity, minHeight: 78)
        .background(
            RadialGradient(colors: [pink.opacity(0.10), .clear], center: .center, startRadius: 4, endRadius: 135)
        )
        .onAppear { flow = true }.accessibilityHidden(true)
    }
}

struct Panel: View {
    @ObservedObject var bridge: Bridge
    @ViewState private var revoke: Device?
    @ViewState private var change: Device?
    @Environment(\.accessibilityReduceMotion) var quiet

    var body: some View {
        VStack(spacing: 0) {
            HStack(spacing: 10) {
                Image(nsImage: NSImage(named: "Mark") ?? NSImage())
                    .renderingMode(.template).resizable().frame(width: 32, height: 32).foregroundStyle(pink)
                Text("Bivak Bridge").font(.system(size: 21, weight: .semibold, design: .serif))
                Spacer()
                if bridge.pairing {
                    Button(tr("Отмена", "Cancel")) { bridge.cancel() }
                        .buttonStyle(.plain).foregroundStyle(subtle).keyboardShortcut(.cancelAction)
                } else {
                    HStack(spacing: 6) {
                        Circle().fill(bridge.anyOnline ? green : subtle).frame(width: 7, height: 7)
                        Text(
                            bridge.anyOnline
                                ? tr("В сети", "Online")
                                : bridge.omp == false
                                    ? tr("Нет OMP", "Missing OMP")
                                    : bridge.omp == nil
                                        ? tr("Запуск", "Starting")
                                        : bridge.phones.isEmpty
                                            ? tr("Готов", "Ready") : tr("Подключение", "Connecting")
                        )
                        .font(.system(size: 12, weight: .medium)).foregroundStyle(subtle)
                    }
                }
            }
            .padding(.horizontal, 24).padding(.bottom, 12).padding(.top, 10)
            ScrollView {
                VStack(spacing: 18) {
                    if bridge.pairing { enrollment } else { home }
                }.padding(.horizontal, 25).padding(.vertical, 10)
            }
            .scrollIndicators(.automatic)
        }
        .frame(width: 448, height: 570)
        .background(Color(red: 0.054, green: 0.052, blue: 0.067).ignoresSafeArea())
        .foregroundStyle(Color.white)
        .tint(pink)
        .preferredColorScheme(.dark)
        .animation(quiet ? nil : .easeInOut(duration: 0.21), value: bridge.pairing)
        .animation(quiet ? nil : .easeInOut(duration: 0.18), value: bridge.claim?.device.id)
        .alert(
            tr("Отозвать доступ?", "Revoke access?"),
            isPresented: Binding(
                get: { revoke != nil }, set: { if !$0 { revoke = nil } }), presenting: revoke
        ) { d in
            Button(tr("Отозвать", "Revoke"), role: .destructive) { bridge.revoke(d) }
            Button(tr("Отмена", "Cancel"), role: .cancel) {}
        } message: { d in
            Text(revokeWarning(d))
        }
        .alert(
            tr("Изменить доступ?", "Change access?"),
            isPresented: Binding(
                get: { change != nil }, set: { if !$0 { change = nil } }), presenting: change
        ) { d in
            Button(d.control ? tr("Только чтение", "View only") : tr("Разрешить управление", "Allow control")) {
                bridge.change(d)
            }
            Button(tr("Отмена", "Cancel"), role: .cancel) {}
        } message: { d in
            Text(d.label + " · " + (d.control ? downgradeWarning : controlWarning))
        }
    }

    private var downgradeWarning: String {
        tr(
            "Сеансы OMP, запущенные через Bridge, остановятся. Для комнат, открытых вручную, выполните /collab stop.",
            "Sessions started by Bridge will stop. For manually shared rooms, run /collab stop.")
    }
    private func revokeWarning(_ d: Device) -> String {
        let text =
            d.control
            ? downgradeWarning
            : tr(
                "Чтобы отключить уже выданные ссылки, выполните /collab stop в каждом диалоге.",
                "Run /collab stop in each conversation to invalidate existing links.")
        return d.label + " · " + text
    }
    private var controlWarning: String {
        tr(
            "Агент сможет запускать команды и менять файлы с вашими правами на Mac.",
            "The agent can run commands and change files with your Mac account's permissions.")
    }
    private func title(_ text: String) -> some View {
        Text(text).font(.system(size: 22, weight: .semibold)).multilineTextAlignment(.center)
    }
    private func detail(_ text: String) -> some View {
        Text(text).font(.system(size: 13)).lineSpacing(3).foregroundStyle(subtle)
            .multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true)
    }
    private var add: some View {
        Button(action: bridge.pair) {
            Label(tr("Добавить телефон", "Add phone"), systemImage: "qrcode.viewfinder")
        }
        .buttonStyle(Primary()).disabled(bridge.omp != true || bridge.vaultLocked)
        .opacity(bridge.omp != true || bridge.vaultLocked ? 0.4 : 1)
    }

    @ViewBuilder private var home: some View {
        if let message = bridge.warning {
            HStack(alignment: .top, spacing: 9) {
                Image(systemName: "exclamationmark.circle").foregroundStyle(pink)
                Text(message).font(.callout).fixedSize(horizontal: false, vertical: true)
                Spacer(minLength: 0)
                Button {
                    bridge.warning = nil
                } label: {
                    Image(systemName: "xmark")
                }.buttonStyle(.plain)
            }.padding(12).background(pink.opacity(0.1), in: RoundedRectangle(cornerRadius: 12))
        }
        if bridge.vaultLocked {
            detail(
                tr(
                    "Не все телефоны доступны. Разблокируйте Связку ключей.",
                    "Some phones are unavailable. Unlock Keychain."))
            Button(tr("Попробовать снова", "Try again"), action: bridge.unlock)
        }
        if bridge.omp == false {
            title(tr("Где установлен OMP?", "Where is OMP installed?"))
            detail(
                tr(
                    "Укажите файл omp, чтобы Bridge мог запускать ваши диалоги.",
                    "Choose your omp executable so Bridge can start conversations."))
            Button(action: bridge.chooseOMP) { Label(tr("Выбрать omp", "Choose omp"), systemImage: "terminal") }
                .buttonStyle(Primary())
        }
        if !bridge.phones.isEmpty {
            Plate {
                ForEach(bridge.phones) { d in
                    if d.id != bridge.phones.first?.id { Divider().padding(.leading, 60) }
                    phone(d)
                }
            }
            if bridge.omp != false { add }
        } else if bridge.omp != false {
            VStack(spacing: 9) {
                LinkArt()
                title(tr("Ваш Mac в Bivak", "Your Mac in Bivak"))
                detail(
                    tr(
                        "Откройте диалоги OMP на телефоне. Для новых чатов выберите папку на Mac.",
                        "Open OMP chats on your phone. Choose a Mac folder to start new chats."))
            }
            add
        }
        Plate {
            HStack(spacing: 12) {
                Symbol(name: "folder")
                VStack(alignment: .leading, spacing: 3) {
                    Text(tr("Папка проекта", "Project folder")).fontWeight(.medium)
                    Text(
                        bridge.root.isEmpty
                            ? tr("Только открытые комнаты OMP", "Shared OMP chats only")
                            : (bridge.root as NSString).abbreviatingWithTildeInPath
                    )
                    .font(.system(size: 12)).foregroundStyle(subtle).lineLimit(1).truncationMode(.middle).help(
                        bridge.root)
                }
                Spacer(minLength: 0)
                if bridge.root.isEmpty {
                    Button(tr("Выбрать", "Choose"), action: bridge.chooseFolder).buttonStyle(.plain)
                        .foregroundStyle(pink)
                } else {
                    Menu {
                        Button(tr("Сменить папку…", "Change folder…"), action: bridge.chooseFolder)
                        Button(tr("Отключить папку", "Remove folder")) { bridge.setFolder("") }
                    } label: {
                        Image(systemName: "ellipsis.circle")
                    }
                    .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
                }
            }.padding(14)
            Divider().padding(.leading, 60)
            HStack(spacing: 12) {
                Symbol(name: "power")
                Text(tr("Запускать при входе", "Open at login")).fontWeight(.medium)
                Spacer()
                Toggle(
                    tr("Автозапуск", "Launch at login"),
                    isOn: Binding(
                        get: { bridge.agentStatus == .enabled || bridge.agentStatus == .requiresApproval },
                        set: { bridge.login($0) })
                ).labelsHidden().toggleStyle(.switch).controlSize(.small)
            }.padding(14)
            if bridge.agentStatus == .requiresApproval {
                Button(tr("Разрешить в системных настройках", "Allow in System Settings")) {
                    SMAppService.openSystemSettingsLoginItems()
                }.buttonStyle(.plain).foregroundStyle(pink).padding(.bottom, 14)
            }
        }
        detail(
            tr(
                "Закройте окно, и Bridge останется в строке меню. Для связи Mac должен быть включён и не спать.",
                "Close the window to keep Bridge in the menu bar. Your Mac needs to stay awake and online.")
        )
        .padding(.bottom, 12)
    }

    private func phone(_ d: Device) -> some View {
        let state = bridge.states[d.id] ?? "connecting"
        return HStack(spacing: 12) {
            Symbol(name: "iphone")
            VStack(alignment: .leading, spacing: 4) {
                Text(d.label).fontWeight(.semibold).lineLimit(1).truncationMode(.middle)
                HStack(spacing: 6) {
                    Circle().fill(state == "online" ? green : subtle).frame(width: 6, height: 6)
                    Text(
                        state == "online"
                            ? tr("Мост в сети", "Bridge online")
                            : state == "offline" ? tr("Нет связи", "Offline") : tr("Подключение", "Connecting"))
                    Text("·")
                    Text(d.control ? tr("Управление", "Control") : tr("Просмотр", "View only"))
                }.font(.system(size: 12)).foregroundStyle(subtle)
            }
            Spacer(minLength: 0)
            Menu {
                Button(d.control ? tr("Только чтение", "View only") : tr("Разрешить управление", "Allow control"))
                { change = d }
                Divider()
                Button(tr("Отозвать доступ…", "Revoke access…"), role: .destructive) { revoke = d }
            } label: {
                Image(systemName: "ellipsis.circle")
            }
            .menuStyle(.borderlessButton).menuIndicator(.hidden).fixedSize()
        }.padding(14)
    }

    @ViewBuilder private var enrollment: some View {
        if let claim = bridge.claim {
            VStack(spacing: 10) {
                Image(systemName: "iphone.gen3").font(.system(size: 34)).foregroundStyle(pink)
                title(claim.device.label)
                detail(tr("Сверьте код на телефоне и Mac.", "Compare the codes on your phone and Mac."))
                Text(claim.pin).font(.system(size: 43, weight: .medium, design: .monospaced))
                    .tracking(6).foregroundStyle(pink).padding(.vertical, 14)
            }
            Plate {
                HStack(spacing: 12) {
                    Symbol(name: "terminal")
                    Text(tr("Управление OMP", "Control OMP")).fontWeight(.medium)
                    Spacer()
                    Toggle(tr("Разрешить управление", "Allow control"), isOn: $bridge.allowControl)
                        .labelsHidden().toggleStyle(.switch).controlSize(.small)
                }.padding(14)
                Text(
                    bridge.allowControl
                        ? controlWarning
                        : tr(
                            "Только просмотр опубликованных диалогов. Команды и новые чаты недоступны.",
                            "Read shared chats only. Commands and new chats are unavailable.")
                )
                .font(.callout).foregroundStyle(subtle).lineSpacing(2).fixedSize(horizontal: false, vertical: true)
                .frame(maxWidth: .infinity, alignment: .leading).padding([.horizontal, .bottom], 15)
            }.disabled(bridge.approving)
            Button(action: bridge.approve) {
                Text(
                    bridge.approving
                        ? tr("Подключаю…", "Connecting…")
                        : tr("Код совпадает, привязать", "Codes match, pair phone"))
            }.buttonStyle(Primary()).disabled(bridge.approving)
        } else if let invite = bridge.invitation {
            title(tr("Привязка телефона", "Pair your phone"))
            detail(
                tr(
                    "В Bivak откройте Настройки → Компьютеры → Привязать компьютер и отсканируйте код.",
                    "In Bivak, open Settings → Computers → Pair computer and scan this code."))
            Image(nsImage: invite.image).interpolation(.none).resizable()
                .frame(width: invite.image.size.width, height: invite.image.size.height)
                .padding(3).background(Color.white, in: RoundedRectangle(cornerRadius: 22))
                .clipShape(RoundedRectangle(cornerRadius: 22))
                .accessibilityLabel(tr("Одноразовый QR-код", "One-time QR code"))
            TimelineView(.periodic(from: Date(), by: 1)) { context in
                let time = max(0, Int(ceil(invite.expires.timeIntervalSince(context.date))))
                HStack(spacing: 6) {
                    Image(systemName: "timer")
                    Text(tr("Код действует ещё", "Code expires in"))
                    Text(String(format: "%d:%02d", time / 60, time % 60)).monospacedDigit()
                }.foregroundStyle(pink).font(.system(size: 13, weight: .medium))
            }
        } else {
            Spacer().frame(height: 115)
            ProgressView().controlSize(.regular)
            detail(tr("Получаю код…", "Preparing code…"))
        }
    }
}
