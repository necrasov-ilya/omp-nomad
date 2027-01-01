import CoreGraphics
import Foundation
import ImageIO

// Vector paths from brand/B-symbol.svg. Kept in pixel-independent coordinates.
func draw(_ n: Int, _ path: String, badge: Bool = false) {
    let c = CGContext(
        data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: n * 4,
        space: CGColorSpaceCreateDeviceRGB(), bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue)!
    c.translateBy(x: 0, y: CGFloat(n))
    c.scaleBy(x: CGFloat(n) / 256, y: -CGFloat(n) / 256)
    if !badge {
        let tile = CGPath(
            roundedRect: CGRect(x: 21, y: 21, width: 214, height: 214), cornerWidth: 48, cornerHeight: 48,
            transform: nil)
        c.saveGState()
        c.setShadow(offset: CGSize(width: 0, height: -4), blur: 10, color: CGColor(gray: 0, alpha: 0.32))
        c.addPath(tile)
        c.fillPath()
        c.restoreGState()
        c.addPath(tile)
        c.clip()
        let colors = [
            CGColor(red: 0.25, green: 0.12, blue: 0.20, alpha: 1),
            CGColor(red: 0.085, green: 0.065, blue: 0.11, alpha: 1),
        ]
        c.drawLinearGradient(
            CGGradient(colorsSpace: nil, colors: colors as CFArray, locations: nil)!,
            start: CGPoint(x: 110, y: 18), end: CGPoint(x: 150, y: 210),
            options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
        c.translateBy(x: 128, y: 128)
        c.scaleBy(x: 0.70, y: 0.70)
        c.translateBy(x: -128, y: -128)
    }
    let b = CGMutablePath()
    b.move(to: .init(x: 38, y: 44))
    b.addQuadCurve(to: .init(x: 58, y: 24), control: .init(x: 38, y: 24))
    b.addLine(to: .init(x: 129, y: 24))
    func curve(_ a: CGFloat, _ b1: CGFloat, _ d: CGFloat, _ e: CGFloat, _ x: CGFloat, _ y: CGFloat) {
        b.addCurve(to: .init(x: x, y: y), control1: .init(x: a, y: b1), control2: .init(x: d, y: e))
    }
    curve(180, 24, 207, 45, 207, 79)
    curve(207, 101, 195, 117, 176, 124)
    curve(200, 129, 217, 146, 217, 172)
    curve(217, 211, 187, 232, 138, 232)
    b.addLine(to: .init(x: 58, y: 232))
    b.addQuadCurve(to: .init(x: 38, y: 212), control: .init(x: 38, y: 232))
    b.closeSubpath()
    b.move(to: .init(x: 66, y: 195))
    for (x, y) in [(100, 144), (116, 168), (144, 126), (190, 195)] { b.addLine(to: .init(x: x, y: y)) }
    b.closeSubpath()
    b.move(to: .init(x: 104, y: 43))
    curve(112.8, 72.6, 114.4, 74.2, 144, 83)
    curve(114.4, 91.8, 112.8, 93.4, 104, 123)
    curve(95.2, 93.4, 93.6, 91.8, 64, 83)
    curve(93.6, 74.2, 95.2, 72.6, 104, 43)
    b.closeSubpath()
    c.addPath(b)
    if badge {
        c.setFillColor(CGColor(gray: 0, alpha: 1))
        c.fillPath(using: .evenOdd)
    } else {
        c.clip(using: .evenOdd)
        let colors = [
            CGColor(red: 1, green: 0.76, blue: 0.83, alpha: 1), CGColor(red: 1, green: 0.40, blue: 0.59, alpha: 1),
        ]
        c.drawLinearGradient(
            CGGradient(colorsSpace: nil, colors: colors as CFArray, locations: nil)!,
            start: CGPoint(x: 65, y: 24), end: CGPoint(x: 178, y: 227),
            options: [.drawsBeforeStartLocation, .drawsAfterEndLocation])
    }
    let dest = CGImageDestinationCreateWithURL(
        URL(fileURLWithPath: path) as CFURL, "public.png" as CFString, 1, nil)!
    CGImageDestinationAddImage(dest, c.makeImage()!, nil)
    precondition(CGImageDestinationFinalize(dest))
}
let out = CommandLine.arguments[1]
for n in [16, 32, 128, 256, 512] {
    draw(n, out + "/Bivak.iconset/icon_\(n)x\(n).png")
    draw(n * 2, out + "/Bivak.iconset/icon_\(n)x\(n)@2x.png")
}
draw(54, out + "/Mark.png", badge: true)
// Build a PNG-backed .icns container without iconutil (unavailable on some CI hosts).
func element(_ type: String, _ payload: Data) -> Data {
    var count = UInt32(payload.count + 8).bigEndian
    return Data(type.utf8) + withUnsafeBytes(of: &count) { Data($0) } + payload
}
var items = Data()
for (n, small, retina) in [
    (16, "icp4", "ic11"), (32, "icp5", "ic12"), (128, "ic07", "ic13"), (256, "ic08", "ic14"),
    (512, "ic09", "ic10"),
] {
    let path = out + "/Bivak.iconset/icon_\(n)x\(n)"
    items.append(element(small, try Data(contentsOf: URL(fileURLWithPath: path + ".png"))))
    items.append(element(retina, try Data(contentsOf: URL(fileURLWithPath: path + "@2x.png"))))
}
try element("icns", items).write(to: URL(fileURLWithPath: out + "/Bivak.icns"))
