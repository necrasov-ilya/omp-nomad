import AppKit
import CoreImage
import CoreImage.CIFilterBuiltins
import Foundation
import Security

enum UIStrings {
    static let russian = Locale.preferredLanguages.first?.hasPrefix("ru") == true
}

func tr(_ ru: String, _ en: String) -> String {
    UIStrings.russian ? ru : en
}

struct Device: Codable, Identifiable {
    let id: String
    let label: String
    let name: String
    let key: String
    var control: Bool

    var config: [String: Any] {
        ["id": id, "name": name, "key": key, "control": control]
    }

    var valid: Bool {
        guard UUID(uuidString: id) != nil, key.utf8.count == 43, !name.isEmpty, name.unicodeScalars.count <= 48,
            name == Claim.safeLabel(name)
        else { return false }
        let decoded = Data(
            base64Encoded: key.replacingOccurrences(of: "-", with: "+")
                .replacingOccurrences(of: "_", with: "/") + "=")
        guard let decoded, decoded.count == 32 else { return false }
        let encoded = decoded.base64EncodedString().replacingOccurrences(of: "+", with: "-")
            .replacingOccurrences(of: "/", with: "_").dropLast()
        return encoded == key
    }
}

// Neither the QR invitation nor a durable phone secret is written to app preferences.
// Keep permissions with the credential, out of the editable login configuration.
enum DeviceVault {
    enum Failure: Error { case inaccessible }

    static func query(_ id: String) -> [String: Any] {
        [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: "dev.bivak.bridge.mac.device",
            kSecAttrAccount as String: id,
        ]
    }

    static func read(_ id: String) throws -> Device {
        var q = query(id)
        q[kSecReturnData as String] = true
        var item: CFTypeRef?
        guard SecItemCopyMatching(q as CFDictionary, &item) == errSecSuccess,
            let data = item as? Data, let d = try? JSONDecoder().decode(Device.self, from: data),
            d.id == id, d.valid
        else { throw Failure.inaccessible }
        return d
    }

    static func save(_ device: Device, fresh: Bool) throws {
        guard device.valid else { throw Failure.inaccessible }
        var attrs: [String: Any] = [kSecValueData as String: try JSONEncoder().encode(device)]
        let result: OSStatus
        if fresh {
            attrs[kSecAttrLabel as String] = "Bivak Bridge · " + device.label
            result = SecItemAdd(query(device.id).merging(attrs) { $1 } as CFDictionary, nil)
        } else {
            result = SecItemUpdate(query(device.id) as CFDictionary, attrs as CFDictionary)
        }
        guard result == errSecSuccess else { throw Failure.inaccessible }
    }

    static func remove(_ id: String) throws {
        let status = SecItemDelete(query(id) as CFDictionary)
        guard status == errSecSuccess || status == errSecItemNotFound else { throw Failure.inaccessible }
    }
}

struct Invitation {
    let expires: Date
    let image: NSImage

    init?(code: String, expires: TimeInterval) {
        guard code.hasPrefix("bivak://pair/v2#"), code.utf8.count <= 640 else { return nil }
        let filter = CIFilter.qrCodeGenerator()
        filter.message = Data(code.utf8)
        filter.correctionLevel = "M"
        guard let qr = filter.outputImage else { return nil }
        // Render whole modules, including a four-module quiet zone. No files or clipboard.
        guard let modules = qr.cgImage ?? CIContext().createCGImage(qr, from: qr.extent) else { return nil }
        let side = modules.width + 8
        let scale = max(2, Int((272.0 / Double(side)).rounded()))
        let pixelSize = side * scale * 2
        guard
            let context = CGContext(
                data: nil, width: pixelSize, height: pixelSize, bitsPerComponent: 8,
                bytesPerRow: 0, space: CGColorSpaceCreateDeviceGray(),
                bitmapInfo: CGImageAlphaInfo.none.rawValue)
        else { return nil }
        context.interpolationQuality = .none
        context.setShouldAntialias(false)
        context.setFillColor(gray: 1, alpha: 1)
        let bounds = CGRect(x: 0, y: 0, width: pixelSize, height: pixelSize)
        context.fill(bounds)
        let quiet = CGFloat(4 * scale * 2)
        context.draw(modules, in: bounds.insetBy(dx: quiet, dy: quiet))
        guard let bitmap = context.makeImage() else { return nil }
        self.image = NSImage(cgImage: bitmap, size: NSSize(width: pixelSize / 2, height: pixelSize / 2))
        self.expires = Date(timeIntervalSince1970: expires)
    }
}

struct Claim {
    let device: Device
    let pin: String
    static func safeLabel(_ string: String) -> String {
        let clean = string.unicodeScalars.filter {
            !CharacterSet.controlCharacters.contains($0) && !CharacterSet.newlines.contains($0)
        }
        return String(String(clean).trimmingCharacters(in: .whitespacesAndNewlines).unicodeScalars.prefix(48))
    }
    init?(label: String, name: String, key: String, pin: String) {
        let title = Self.safeLabel(label)
        let d = Device(
            id: UUID().uuidString.lowercased(), label: title.isEmpty ? "Android" : title,
            name: name, key: key, control: false)
        guard d.valid, pin.utf8.count == 6, pin.utf8.allSatisfy({ (48...57).contains($0) }) else { return nil }
        device = d
        self.pin = pin
    }
}
