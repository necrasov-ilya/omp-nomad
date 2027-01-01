import AppKit
import CoreImage

@main enum Check {
    static func main() throws {
        let temp = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
        defer { try? FileManager.default.removeItem(at: temp) }
        var first = try InstanceLock(in: temp)
        precondition(first != nil)
        let duplicate = try InstanceLock(in: temp)
        precondition(duplicate == nil)
        first = nil
        let again = try InstanceLock(in: temp)
        precondition(again != nil)

        let test = "bivak://pair/v2#" + String(repeating: "Ag", count: 100)
        guard let qr = Invitation(code: test, expires: 0), qr.image.size.width >= 220 else {
            fatalError("Could not render a test invitation")
        }
        let text = String(repeating: "A", count: 43)
        let valid = Claim(label: "  Paper\nPhone\u{202e}  ", name: "Mac", key: text, pin: "058610")
        precondition(valid?.device.label == "PaperPhone")
        precondition(valid?.device.control == false)
        precondition(valid?.device.config["key"] as? String == text)
        precondition(Claim(label: "Phone", name: "Mac", key: text, pin: "abc123") == nil)
        precondition(Claim(label: "Phone", name: "Mac", key: text + "X", pin: "000000") == nil)
        precondition(Claim(label: "Phone", name: "Mac", key: String(text.dropLast()) + "B", pin: "000000") == nil)
        precondition(Invitation(code: "bivak://pair/v1#expired", expires: 0) == nil)
        precondition(BridgeHelper.path(preferred: "/foo:/bar").contains("/foo") == false)
        precondition(BridgeHelper.path(preferred: "/bin/omp-test").hasPrefix("/bin/omp-test:"))
        print("OK • QR rendering, claims, configuration, helper search, duplicate launch, restart")
    }
}
