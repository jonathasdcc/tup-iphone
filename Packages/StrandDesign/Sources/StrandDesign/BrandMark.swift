import SwiftUI

// MARK: - BrandMark — the Tup logo mark
//
// The two-piece T (bar and stem) on a black disc, used as a hero on onboarding, "about" and empty states,
// and as the fallback avatar. The outline is the one of the app icon (visual/t-premium), drawn here as a
// flat shape so it stays crisp from a 22pt avatar to a 120pt hero.

public struct BrandMark: View {

    /// Edge length of the square mark; everything scales from this.
    public var size: CGFloat

    public init(size: CGFloat = 120) {
        self.size = size
    }

    public var body: some View {
        ZStack {
            Circle()
                .fill(
                    LinearGradient(
                        colors: [Color(hex: "#17191B"), Color(hex: "#000000")],
                        startPoint: .top,
                        endPoint: .bottom
                    )
                )
                .overlay(Circle().strokeBorder(Color(hex: "#1B1D21"), lineWidth: max(1, size * 0.008)))
            TupMarkShape()
                .fill(Color(hex: "#00E055"))
                .frame(width: size * 0.56, height: size * 0.56 * TupMarkShape.heightToWidth)
        }
        .frame(width: size, height: size)
        .accessibilityElement(children: .ignore)
        .accessibilityLabel(Text(verbatim: "Tup"))
        .accessibilityAddTraits(.isImage)
    }
}

/// The T outline, in the icon's own drawing units (x 62...1450, y 80...968), fitted to the given rect.
public struct TupMarkShape: Shape {
    /// Height over width of the outline, for callers that size the frame.
    public static let heightToWidth: CGFloat = (968 - 80) / (1450 - 62)

    public init() {}

    public func path(in rect: CGRect) -> Path {
        let scale = min(rect.width / (1450 - 62), rect.height / (968 - 80))
        let left = rect.midX - scale * (1450 - 62) / 2
        let top = rect.midY - scale * (968 - 80) / 2
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint {
            CGPoint(x: left + (x - 62) * scale, y: top + (y - 80) * scale)
        }
        var path = Path()
        // Bar
        path.move(to: p(425, 80))
        path.addLine(to: p(1450, 80))
        path.addLine(to: p(1360, 224))
        path.addCurve(to: p(1190, 322), control1: p(1322, 285), control2: p(1262, 322))
        path.addLine(to: p(225, 322))
        path.addCurve(to: p(62, 368), control1: p(160, 322), control2: p(110, 338))
        path.addLine(to: p(232, 172))
        path.addCurve(to: p(425, 80), control1: p(290, 108), control2: p(345, 80))
        path.closeSubpath()
        // Stem
        path.move(to: p(755, 385))
        path.addLine(to: p(937, 385))
        path.addLine(to: p(725, 825))
        path.addCurve(to: p(500, 968), control1: p(684, 910), control2: p(610, 968))
        path.addLine(to: p(352, 968))
        path.addLine(to: p(592, 470))
        path.addCurve(to: p(755, 385), control1: p(620, 412), control2: p(672, 385))
        path.closeSubpath()
        return path
    }
}

#if DEBUG
#Preview("BrandMark — sizes") {
    HStack(spacing: 28) {
        BrandMark(size: 120)
        BrandMark(size: 72)
        BrandMark(size: 28)
    }
    .padding(48)
    .background(StrandPalette.surfaceBase)
    .preferredColorScheme(.dark)
}
#endif
