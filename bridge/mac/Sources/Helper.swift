import Foundation

// A single private stdio pipe connects the menu-bar process and the embedded Go worker.
// The worker never sees a key on the command line or in its environment.
final class BridgeHelper {
    private let process = Process()
    private let pipe = Pipe()
    private let events = Pipe()
    private let writer = DispatchQueue(label: "dev.bivak.bridge.send")
    private var stopped = false

    static func path(preferred: String) -> String {
        let home = FileManager.default.homeDirectoryForCurrentUser.path
        let paths = [
            "\(home)/.bun/bin", "\(home)/.local/bin", "/opt/homebrew/bin", "/usr/local/bin",
            "/usr/bin", "/bin", "/usr/sbin", "/sbin",
        ]
        return
            ((preferred.isEmpty || !preferred.hasPrefix("/") || preferred.contains(":"))
            ? paths : [preferred] + paths).joined(separator: ":")
    }

    func run(
        preferred: String, receive: @escaping ([String: Any]) -> Void,
        terminated: @escaping () -> Void
    ) throws {
        guard let helper = Bundle.main.url(forResource: "bivak-bridge", withExtension: nil) else {
            throw CocoaError(.fileNoSuchFile)
        }
        var environment = ProcessInfo.processInfo.environment
        environment["PATH"] = Self.path(preferred: preferred)
        process.environment = environment
        process.executableURL = helper
        process.arguments = ["desktop"]
        process.currentDirectoryURL = FileManager.default.homeDirectoryForCurrentUser
        process.standardInput = pipe
        process.standardOutput = events
        process.standardError = FileHandle.nullDevice
        try process.run()
        let input = events.fileHandleForReading
        DispatchQueue.global(qos: .userInitiated).async {
            var pending = Data()
            // Read until EOF before announcing termination, so the final approval is not lost.
            while true {
                let chunk = input.availableData
                if chunk.isEmpty { break }
                pending.append(chunk)
                if pending.count > 262144 { break }
                while let end = pending.firstIndex(of: 10) {
                    let line = Data(pending[..<end])
                    pending.removeSubrange(...end)
                    if let event = try? JSONSerialization.jsonObject(with: line) as? [String: Any] {
                        DispatchQueue.main.async { receive(event) }
                    }
                }
            }
            DispatchQueue.main.async { terminated() }
        }
    }

    @discardableResult
    func send(_ payload: [String: Any]) -> Bool {
        guard !stopped, process.isRunning, var msg = try? JSONSerialization.data(withJSONObject: payload) else {
            return false
        }
        msg.append(10)
        let message = msg
        let out = pipe.fileHandleForWriting
        writer.async { try? out.write(contentsOf: message) }
        return true
    }

    func stop() {
        guard !stopped else { return }
        stopped = true
        try? pipe.fileHandleForWriting.close()
        if process.isRunning { process.terminate() }
    }
    deinit { stop() }
}

/// The OS releases this lock even when the owner crashes. Never unlink the file
/// while the app is running, otherwise a second copy could acquire a new inode.
final class InstanceLock {
    private let fd: Int32
    init?(in directory: URL) throws {
        try FileManager.default.createDirectory(
            at: directory, withIntermediateDirectories: true,
            attributes: [.posixPermissions: 0o700])
        let file = open(
            directory.appendingPathComponent("owner.lock").path,
            O_CREAT | O_RDWR | O_NOFOLLOW | O_CLOEXEC, 0o600)
        guard file >= 0 else { throw CocoaError(.fileWriteUnknown) }
        guard flock(file, LOCK_EX | LOCK_NB) == 0 else {
            let busy = errno == EWOULDBLOCK
            close(file)
            if busy { return nil }
            throw CocoaError(.fileWriteUnknown)
        }
        fd = file
    }
    deinit { close(fd) }
}
