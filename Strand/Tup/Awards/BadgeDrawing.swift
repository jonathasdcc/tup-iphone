import UIKit

/// An award's badge as shapes instead of a picture, so it is sharp at whatever size it is shown. One command a
/// line, on a square of 120 by 120, the same files the Android app reads:
///
/// `T sx sy dx dy` opens a group, `K path` opens one cut to a shape, `Z` closes either; `H inner outer` is the glow
/// behind the diamonds; `F colour path` fills; `S` and `E colour width path` draw a line with round or plain ends;
/// `C colour x y r` is a disc, `O colour width x y r` a ring and `R colour x y w h r` a rounded box.
enum BadgeDrawing {
    private static let side: CGFloat = 120

    /// Drawn for exactly the pixels it takes on screen.
    static func image(_ text: String, points: CGFloat, scale: CGFloat) -> UIImage {
        let format = UIGraphicsImageRendererFormat()
        format.scale = scale
        format.opaque = false
        return UIGraphicsImageRenderer(size: CGSize(width: points, height: points), format: format).image { c in
            c.cgContext.scaleBy(x: points / side, y: points / side)
            draw(text, c.cgContext)
        }
    }

    static func draw(_ text: String, _ ctx: CGContext) {
        text.split(whereSeparator: \.isNewline).forEach { line(String($0), ctx) }
    }

    private static func line(_ line: String, _ ctx: CGContext) {
        /// The words after the letter, the last one holding whatever is left.
        func words(_ n: Int) -> [String] { line.dropFirst(2).split(separator: " ", maxSplits: n - 1).map(String.init) }
        func numbers(_ from: Int) -> [CGFloat] { line.split(separator: " ").dropFirst(from).compactMap { Double($0).map { CGFloat($0) } } }
        func ellipse(_ n: ArraySlice<CGFloat>) -> CGRect {
            let v = Array(n)
            return CGRect(x: v[0] - v[2], y: v[1] - v[2], width: v[2] * 2, height: v[2] * 2)
        }
        switch line.first {
        case "Z": ctx.restoreGState()
        case "T":
            let n = numbers(1)
            ctx.saveGState()
            guard n.count == 4 else { return }
            ctx.translateBy(x: n[2], y: n[3])
            ctx.scaleBy(x: n[0], y: n[1])
        case "K":
            ctx.saveGState()
            ctx.addPath(path(String(line.dropFirst(2))))
            ctx.clip()
        case "H":
            let w = words(2)
            let middle = CGPoint(x: side / 2, y: side / 2)
            guard w.count == 2, let glow = CGGradient(colorsSpace: CGColorSpace(name: CGColorSpace.sRGB), colors: [colour(w[0]), colour(w[0]), colour(w[1])] as CFArray, locations: [0, 0.55, 1]) else { return }
            ctx.drawRadialGradient(glow, startCenter: middle, startRadius: 0, endCenter: middle, endRadius: side / 2, options: [])
        case "F":
            let w = words(2)
            guard w.count == 2 else { return }
            ctx.setFillColor(colour(w[0]))
            ctx.addPath(path(w[1]))
            ctx.fillPath()
        case "S", "E":
            let w = words(3)
            guard w.count == 3, let width = Double(w[1]) else { return }
            stroke(ctx, colour(w[0]), CGFloat(width), round: line.first == "S")
            ctx.addPath(path(w[2]))
            ctx.strokePath()
        case "C":
            let n = numbers(2)
            guard n.count == 3 else { return }
            ctx.setFillColor(colour(words(2)[0]))
            ctx.fillEllipse(in: ellipse(n[0...]))
        case "O":
            let n = numbers(2)
            guard n.count == 4 else { return }
            stroke(ctx, colour(words(2)[0]), n[0], round: false)
            ctx.strokeEllipse(in: ellipse(n[1...]))
        case "R":
            let n = numbers(2)
            guard n.count == 5 else { return }
            ctx.setFillColor(colour(words(2)[0]))
            let r = min(n[4], n[2] / 2, n[3] / 2)
            ctx.addPath(CGPath(roundedRect: CGRect(x: n[0], y: n[1], width: n[2], height: n[3]), cornerWidth: r, cornerHeight: r, transform: nil))
            ctx.fillPath()
        default: break
        }
    }

    private static func stroke(_ ctx: CGContext, _ colour: CGColor, _ width: CGFloat, round: Bool) {
        ctx.setStrokeColor(colour)
        ctx.setLineWidth(width)
        ctx.setLineCap(round ? .round : .butt)
        ctx.setLineJoin(round ? .round : .miter)
        ctx.setMiterLimit(4)
    }

    /// `rrggbb`, or `aarrggbb`.
    private static func colour(_ hex: String) -> CGColor {
        let v = UInt32(hex, radix: 16) ?? 0
        let alpha = hex.count == 8 ? CGFloat(v >> 24) / 255 : 1
        return CGColor(srgbRed: CGFloat(v >> 16 & 255) / 255, green: CGFloat(v >> 8 & 255) / 255, blue: CGFloat(v & 255) / 255, alpha: alpha)
    }

    /// The path of an SVG `d`, in the absolute commands the files are written with.
    static func path(_ d: String) -> CGPath {
        let path = CGMutablePath()
        let s = Array(d.utf8)
        var i = 0
        var command = UInt8(ascii: "M")
        var at = CGPoint.zero, start = CGPoint.zero, turn: CGPoint?

        func skip() { while i < s.count, s[i] == 32 || s[i] == 44 || s[i] == 10 || s[i] == 9 { i += 1 } }
        func number() -> CGFloat {
            skip()
            let from = i
            var dot = false
            while i < s.count {
                let c = s[i]
                if c == 45 || c == 43 { if i != from { break } }
                else if c == 46 { if dot { break }; dot = true }
                else if c < 48 || c > 57 { break }
                i += 1
            }
            return CGFloat(Double(String(decoding: s[from..<i], as: UTF8.self)) ?? 0)
        }
        func flag() -> Bool { skip(); defer { i += 1 }; return i < s.count && s[i] == 49 }
        func point() -> CGPoint { let x = number(); return CGPoint(x: x, y: number()) }

        while true {
            skip()
            guard i < s.count else { break }
            let before = i
            if s[i] >= 65 { command = s[i]; i += 1 }
            var curved: CGPoint?
            switch command {
            case UInt8(ascii: "M"): at = point(); start = at; path.move(to: at); command = UInt8(ascii: "L")
            case UInt8(ascii: "L"): at = point(); path.addLine(to: at)
            case UInt8(ascii: "H"): at.x = number(); path.addLine(to: at)
            case UInt8(ascii: "V"): at.y = number(); path.addLine(to: at)
            case UInt8(ascii: "Q"): let c = point(); at = point(); path.addQuadCurve(to: at, control: c); curved = c
            case UInt8(ascii: "T"):
                let c = turn.map { CGPoint(x: 2 * at.x - $0.x, y: 2 * at.y - $0.y) } ?? at
                at = point()
                path.addQuadCurve(to: at, control: c)
                curved = c
            case UInt8(ascii: "C"): let a = point(), b = point(); at = point(); path.addCurve(to: at, control1: a, control2: b)
            case UInt8(ascii: "A"):
                let rx = number(), ry = number(), tilt = number() * .pi / 180
                let large = flag(), sweep = flag(), end = point()
                arc(path, at, end, rx, ry, tilt, large, sweep)
                at = end
            case UInt8(ascii: "Z"): path.closeSubpath(); at = start
            default: return path
            }
            turn = curved
            if i == before { break }
        }
        return path
    }

    /// An SVG arc, from its two ends to its centre (SVG 1.1, F.6.5).
    private static func arc(_ path: CGMutablePath, _ a: CGPoint, _ b: CGPoint, _ rx0: CGFloat, _ ry0: CGFloat, _ tilt: CGFloat, _ large: Bool, _ sweep: Bool) {
        var rx = abs(rx0), ry = abs(ry0)
        guard rx > 0, ry > 0, a != b else { path.addLine(to: b); return }
        let c = cos(tilt), s = sin(tilt)
        let dx = (a.x - b.x) / 2, dy = (a.y - b.y) / 2
        let x = c * dx + s * dy, y = c * dy - s * dx
        let need = x * x / (rx * rx) + y * y / (ry * ry)
        if need > 1 { rx *= need.squareRoot(); ry *= need.squareRoot() }
        let under = rx * rx * y * y + ry * ry * x * x
        let k = (max(0, rx * rx * ry * ry - under) / under).squareRoot() * (large == sweep ? -1 : 1)
        let cx = k * rx * y / ry, cy = -k * ry * x / rx
        let centre = CGPoint(x: c * cx - s * cy + (a.x + b.x) / 2, y: s * cx + c * cy + (a.y + b.y) / 2)
        let from = atan2((y - cy) / ry, (x - cx) / rx)
        var turn = atan2((-y - cy) / ry, (-x - cx) / rx) - from
        if sweep, turn < 0 { turn += 2 * .pi }
        if !sweep, turn > 0 { turn -= 2 * .pi }
        let shape = CGAffineTransform(translationX: centre.x, y: centre.y).rotated(by: tilt).scaledBy(x: rx, y: ry)
        path.addRelativeArc(center: .zero, radius: 1, startAngle: from, delta: turn, transform: shape)
    }
}
