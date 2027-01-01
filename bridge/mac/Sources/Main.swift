import AppKit
import SwiftUI

@main enum Main {
    @MainActor static func main() {
        signal(SIGPIPE, SIG_IGN)
        let app = NSApplication.shared
        let controller = MenuController()
        app.delegate = controller
        app.setActivationPolicy(.accessory)
        withExtendedLifetime(controller) { app.run() }
    }
}

@MainActor private final class MenuController: NSObject, NSApplicationDelegate, NSWindowDelegate, NSMenuDelegate {
    private let bridge = Bridge()
    private var item: NSStatusItem?
    private var window: NSWindow?
    private var instance: InstanceLock?

    // LaunchServices normally reopens the existing application. Also serialize manual
    // starts from another copy of the bundle and races with the login item.
    private func acquire() throws -> Bool {
        let id = Bundle.main.bundleIdentifier!
        let directory = try FileManager.default.url(
            for: .applicationSupportDirectory, in: .userDomainMask,
            appropriateFor: nil, create: true
        ).appendingPathComponent(id)
        instance = try InstanceLock(in: directory)
        if instance != nil { return true }
        if !CommandLine.arguments.contains("--background") {
            NSRunningApplication.runningApplications(withBundleIdentifier: id)
                .first { $0.processIdentifier != ProcessInfo.processInfo.processIdentifier }?.activate(options: [])
        }
        return false
    }

    func applicationDidFinishLaunching(_ notification: Notification) {
        do {
            guard try acquire() else {
                NSApp.terminate(nil)
                return
            }
        } catch {
            let alert = NSAlert()
            alert.messageText = tr("Bivak Bridge не запущен", "Bivak Bridge could not start")
            alert.informativeText = tr(
                "Проверьте доступ к папке Application Support.",
                "Check access to your Application Support folder.")
            alert.runModal()
            NSApp.terminate(nil)
            return
        }
        item = NSStatusBar.system.statusItem(withLength: NSStatusItem.squareLength)
        let mark =
            NSImage(named: "Mark") ?? NSImage(systemSymbolName: "desktopcomputer", accessibilityDescription: nil)
        mark?.size = NSSize(width: 20, height: 20)
        mark?.isTemplate = true
        item?.button?.image = mark
        item?.button?.toolTip = "Bivak Bridge"
        let menu = NSMenu()
        menu.delegate = self
        item?.menu = menu

        let bar = NSMenu()
        let commands = NSMenu()
        let group = NSMenuItem()
        group.submenu = commands
        bar.addItem(group)
        commands.addItem(
            withTitle: tr("Закрыть окно", "Close Window"), action: #selector(NSWindow.performClose(_:)),
            keyEquivalent: "w")
        commands.addItem(
            withTitle: tr("Завершить Bivak Bridge", "Quit Bivak Bridge"),
            action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q")
        NSApp.mainMenu = bar

        bridge.show = { [weak self] in self?.present() }
        bridge.launch()
        if !CommandLine.arguments.contains("--background") { present() }
    }

    func menuNeedsUpdate(_ menu: NSMenu) {
        menu.removeAllItems()
        menu.addItem(withTitle: "Bivak Bridge", action: nil, keyEquivalent: "")
        menu.addItem(withTitle: tr("Открыть окно", "Open Window"), action: #selector(present), keyEquivalent: "")
            .target = self
        menu.addItem(
            withTitle: tr("Добавить телефон", "Add phone"), action: #selector(addPhone), keyEquivalent: ""
        ).target = self
        menu.addItem(
            withTitle: tr("Указать путь к OMP…", "Locate OMP…"), action: #selector(locateOMP), keyEquivalent: ""
        ).target = self
        menu.addItem(.separator())
        menu.addItem(
            withTitle: tr("Завершить Bivak Bridge", "Quit Bivak Bridge"),
            action: #selector(NSApplication.terminate(_:)), keyEquivalent: "q")
    }

    @objc private func addPhone() {
        present()
        bridge.pair()
    }

    @objc private func locateOMP() {
        present()
        bridge.chooseOMP()
    }

    @objc private func present() {
        if window == nil {
            let panel = NSWindow(
                contentRect: NSRect(x: 0, y: 0, width: 448, height: 570),
                styleMask: [.titled, .closable, .miniaturizable], backing: .buffered, defer: false)
            panel.title = "Bivak Bridge"
            panel.titleVisibility = .hidden
            panel.titlebarAppearsTransparent = true
            panel.titlebarSeparatorStyle = .none
            panel.isReleasedWhenClosed = false
            panel.appearance = NSAppearance(named: .darkAqua)
            panel.backgroundColor = NSColor(srgbRed: 0.054, green: 0.052, blue: 0.067, alpha: 1)
            panel.contentView = NSHostingView(rootView: Panel(bridge: bridge))
            panel.delegate = self
            panel.center()
            window = panel
        }
        if #available(macOS 14, *) { NSApp.activate() } else { NSApp.activate(ignoringOtherApps: true) }
        if window?.isMiniaturized == true { window?.deminiaturize(nil) }
        window?.makeKeyAndOrderFront(nil)
    }

    func applicationShouldHandleReopen(_ sender: NSApplication, hasVisibleWindows flag: Bool) -> Bool {
        present()
        return true
    }
    func applicationDidBecomeActive(_ notification: Notification) { bridge.refreshLogin() }
    func applicationShouldTerminateAfterLastWindowClosed(_ sender: NSApplication) -> Bool { false }
    func windowWillClose(_ notification: Notification) { bridge.cancel() }
    func applicationWillTerminate(_ notification: Notification) {
        bridge.stop()
        instance = nil
    }
}
