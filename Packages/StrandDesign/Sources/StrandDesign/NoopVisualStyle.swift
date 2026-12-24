import SwiftUI

// MARK: - NOOP visual foundation
//
// These tokens describe the visual treatment used by NOOP's existing views. They deliberately
// contain no navigation, state, or domain semantics: screens keep their current hierarchy and data
// bindings, while cards, gauges, typography, and chrome share one maintainable source of truth.

public enum NoopVisualStyle {
    // Tup's "black with green" identity: the values of Android's BlackTokens (dark) and LightTokens (light).
    public static let canvas = Color(light: "#F2F2F7", dark: "#000000", night: "#0B0C0F")
    public static let surface = Color(light: "#FFFFFF", dark: "#0C0D0F", night: "#17191F")
    public static let surfaceTop = Color(light: "#FFFFFF", dark: "#131417", night: "#1C1F26")
    public static let surfaceBottom = Color(light: "#FFFFFF", dark: "#0C0D0F", night: "#17191F")
    public static let inset = Color(light: "#E6E6EC", dark: "#1C1E22", night: "#23262E")

    public static let border = Color(light: "#DCDCE3", dark: "#1B1D21", night: "#262A32")
    public static let borderHighlight = Color(light: "#DCDCE3", dark: "#1B1D21", night: "#262A32")
    public static let divider = Color(light: "#DCDCE3", dark: "#1B1D21", night: "#262A32")

    public static let primaryText = Color(light: "#111116", dark: "#F5F6F8")
    public static let secondaryText = Color(light: "#50505C", dark: "#A0A5B0")
    public static let tertiaryText = Color(light: "#6B6B78", dark: "#8B909C")

    public static let mint = Color(light: "#006B2B", dark: "#F5F6F8", night: "#00E055")
    public static let mintDeep = Color(light: "#D6F5E0", dark: "#1C1E22", night: "#06351A")
    public static let mintGlow = Color(light: "#008A38", dark: "#FFFFFF", night: "#6BFF9E")

    public static let cardRadius: CGFloat = 18
    public static let compactRadius: CGFloat = 12
    public static let pillRadius: CGFloat = 999
    public static let pagePadding: CGFloat = 18
    public static let cardPadding: CGFloat = 16
    public static let itemGap: CGFloat = 12
    public static let sectionGap: CGFloat = 24
}

/// Shared card/panel treatment: a solid surface on iOS, gradient and soft elevation elsewhere.
/// `tint` is intentionally faint so metric identity never turns the whole card into a coloured tile.
public struct NoopPanelSurface: View {
    public var tint: Color?
    public var cornerRadius: CGFloat
    public var elevated: Bool
    public var surfaceOpacity: Double
    #if !os(iOS)
    @Environment(\.colorScheme) private var scheme
    #endif

    public init(
        tint: Color? = nil,
        cornerRadius: CGFloat = NoopVisualStyle.cardRadius,
        elevated: Bool = false,
        surfaceOpacity: Double = 1
    ) {
        self.tint = tint
        self.cornerRadius = cornerRadius
        self.elevated = elevated
        self.surfaceOpacity = surfaceOpacity
    }

    public var body: some View {
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        #if os(iOS)
        // The Tup card: one flat fill. On black and night the lighter box is the edge; on light it takes a hairline.
        shape
            .fill(NoopVisualStyle.surface)
            .overlay(shape.strokeBorder(Color(light: "#DCDCE3", dark: "#DCDCE300"), lineWidth: 1))
            .opacity(surfaceOpacity)
        #else
        shape
            .fill(
                LinearGradient(
                    colors: [NoopVisualStyle.surfaceTop, NoopVisualStyle.surfaceBottom],
                    startPoint: .top,
                    endPoint: .bottom
                )
            )
            .overlay {
                if let tint {
                    shape.fill(
                        LinearGradient(
                            colors: [tint.opacity(0.055), tint.opacity(0.012), .clear],
                            startPoint: .topLeading,
                            endPoint: .bottomTrailing
                        )
                    )
                }
            }
            .overlay(
                shape.strokeBorder(
                    LinearGradient(
                        colors: [NoopVisualStyle.borderHighlight.opacity(0.72), NoopVisualStyle.border.opacity(0.52)],
                        startPoint: .top,
                        endPoint: .bottom
                    ),
                    lineWidth: 0.8
                )
            )
            .shadow(
                color: scheme == .dark ? .black.opacity(elevated ? 0.34 : 0.18) : .black.opacity(0.10),
                radius: elevated ? 18 : 9,
                x: 0,
                y: elevated ? 10 : 5
            )
            .opacity(surfaceOpacity)
        #endif
    }
}

/// Shared edge-to-edge chrome for sheet and split-view headers. Unlike a card it has no
/// rounded outline or elevation, but it uses the same top-lit surface ramp and divider token.
public struct NoopChromeSurface: View {
    public init() {}

    public var body: some View {
        LinearGradient(
            colors: [NoopVisualStyle.surfaceTop, NoopVisualStyle.surfaceBottom],
            startPoint: .top,
            endPoint: .bottom
        )
        .overlay(alignment: .bottom) {
            Rectangle()
                .fill(NoopVisualStyle.divider)
                .frame(height: 0.5)
        }
    }
}

public extension View {
    func noopPanel(
        tint: Color? = nil,
        cornerRadius: CGFloat = NoopVisualStyle.cardRadius,
        elevated: Bool = false,
        surfaceOpacity: Double = 1
    ) -> some View {
        background {
            NoopPanelSurface(
                tint: tint,
                cornerRadius: cornerRadius,
                elevated: elevated,
                surfaceOpacity: surfaceOpacity
            )
        }
    }
}
