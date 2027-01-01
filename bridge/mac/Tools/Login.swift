import AppKit

// Launch the real menu bar app via LaunchServices, then exit. Removing the login
// item later must never terminate a live OMP session.
let app = Bundle.main.executableURL!.deletingLastPathComponent().deletingLastPathComponent()
    .deletingLastPathComponent()
guard app.pathExtension == "app" else { exit(EXIT_FAILURE) }
let running = NSRunningApplication.runningApplications(withBundleIdentifier: "dev.bivak.bridge.mac")
    .contains { $0.processIdentifier != ProcessInfo.processInfo.processIdentifier }
if !running {
    let options = NSWorkspace.OpenConfiguration()
    options.activates = false
    options.arguments = ["--background"]
    NSWorkspace.shared.openApplication(at: app, configuration: options) { _, error in
        exit(error == nil ? EXIT_SUCCESS : EXIT_FAILURE)
    }
    RunLoop.main.run()
}
