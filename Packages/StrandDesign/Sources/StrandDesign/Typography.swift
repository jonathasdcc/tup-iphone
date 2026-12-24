import SwiftUI
#if canImport(UIKit)
import UIKit
#elseif canImport(AppKit)
import AppKit
#endif

// MARK: - Strand Typography (§9.2)
//
// Figtree (SIL OFL), at the sizes of the Android app's NoopType. The four files ship with the app and the
// widgets under names of their own (TupFigtree-*); where one is missing the system face stands in.
// SF Mono remains reserved for logs. All numeric styles use tabular digits so live values don't reflow.

public enum StrandFont {

    // MARK: Family

    private static func face(_ weight: Font.Weight) -> String {
        switch weight {
        case .medium: return "TupFigtree-Medium"
        case .semibold: return "TupFigtree-SemiBold"
        case .bold, .heavy, .black: return "TupFigtree-Bold"
        default: return "TupFigtree-Regular"
        }
    }

    /// The house face at any size, growing with the phone's text size.
    public static func sans(_ size: CGFloat, _ weight: Font.Weight = .regular, relativeTo style: Font.TextStyle = .body) -> Font {
        .custom(face(weight), size: size, relativeTo: style)
    }

    /// The same face at a size that never changes, for numbers inside gauges and tiles.
    private static func fixed(_ size: CGFloat, weight: Font.Weight) -> Font {
        .custom(face(weight), fixedSize: size)
    }

    // MARK: Scale (§9.2)

    /// Display 64–80 / Bold: the gauge score number, tabular so a changing value never reflows.
    public static func display(_ size: CGFloat = 72) -> Font { fixed(size, weight: .bold).monospacedDigit() }

    /// The tight tracking for big display numbers. Apply alongside `display(_:)` at the use site.
    public static func displayTracking(_ size: CGFloat = 72) -> CGFloat { -size * 0.02 }

    /// A numeric style at an arbitrary size/weight. Tabular so live values align.
    public static func rounded(_ size: CGFloat, weight: Font.Weight = .bold) -> Font { fixed(size, weight: weight).monospacedDigit() }

    public static let title1 = sans(24, .semibold, relativeTo: .title)
    public static let title2 = sans(18, .semibold, relativeTo: .title2)
    public static let headline = sans(15.5, .semibold, relativeTo: .headline)
    public static let body = sans(15)
    public static let subhead = sans(14, relativeTo: .subheadline)
    public static let caption = sans(12, relativeTo: .caption)
    public static let footnote = sans(12, relativeTo: .footnote)

    /// Small section label. Sentence case, no tracking: it names a group, it does not shout.
    public static let overline = sans(13, .medium, relativeTo: .caption2)

    /// `overline` at a custom point size, to fit a small container without losing text scaling.
    public static func overlineScaled(_ size: CGFloat) -> Font { sans(size, .medium, relativeTo: .caption2) }

    /// Mono 13 (SF Mono): raw / log views. Tabular by nature.
    public static let mono = Font.system(size: 13, weight: .regular, design: .monospaced)

    // MARK: Numeric variants (tabular digits)

    /// The tile/value numeral at an arbitrary size/weight.
    public static func number(_ size: CGFloat, weight: Font.Weight = .semibold) -> Font { fixed(size, weight: weight).monospacedDigit() }

    /// Body number, for inline live values that should align.
    public static let bodyNumber = sans(15, .medium).monospacedDigit()

    /// Caption number, for small live values (sparklines, chips).
    public static let captionNumber = sans(12, .medium, relativeTo: .caption).monospacedDigit()

    /// Mono at an arbitrary size.
    public static func mono(_ size: CGFloat, weight: Font.Weight = .regular) -> Font {
        .system(size: size, weight: weight, design: .monospaced)
    }

    /// Section labels take no extra tracking.
    public static let overlineTracking: CGFloat = 0
}

// MARK: - Text helpers

public extension Text {
    /// Style as a section label: sentence case, medium, quiet.
    func strandOverline() -> some View {
        self.font(StrandFont.overline)
            .tracking(StrandFont.overlineTracking)
            .foregroundStyle(StrandPalette.textSecondary)
    }
}

public extension View {
    /// Convenience: an overline-styled label string.
    static func strandOverline(_ string: String) -> some View {
        Text(string).strandOverline()
    }
}

#if DEBUG
#Preview("Typography") {
    ScrollView {
        VStack(alignment: .leading, spacing: 18) {
            Text("88").font(StrandFont.display(72)).tracking(StrandFont.displayTracking(72)).foregroundStyle(StrandPalette.textPrimary)
            Text("Title 1 / Bold 28").font(StrandFont.title1).foregroundStyle(StrandPalette.textPrimary)
            Text("Title 2 / Semibold 22").font(StrandFont.title2).foregroundStyle(StrandPalette.textPrimary)
            Text("Headline / Semibold 17").font(StrandFont.headline).foregroundStyle(StrandPalette.textPrimary)
            Text("Body / Regular 15 — the thread of you, read in full.")
                .font(StrandFont.body).foregroundStyle(StrandPalette.textPrimary)
            Text("Subhead 13").font(StrandFont.subhead).foregroundStyle(StrandPalette.textSecondary)
            Text("Caption 12").font(StrandFont.caption).foregroundStyle(StrandPalette.textSecondary)
            Text("Footnote 11").font(StrandFont.footnote).foregroundStyle(StrandPalette.textTertiary)
            Text("Overline").strandOverline()
            Text("0xAA 41 00 1c crc32=f3a1  mono 13").font(StrandFont.mono).foregroundStyle(StrandPalette.textSecondary)
            HStack(spacing: 4) {
                Text("HRV").font(StrandFont.caption).foregroundStyle(StrandPalette.textSecondary)
                Text("62").font(StrandFont.bodyNumber).foregroundStyle(StrandPalette.textPrimary)
                Text("ms").font(StrandFont.caption).foregroundStyle(StrandPalette.textTertiary)
            }
        }
        .padding(28)
        .frame(maxWidth: .infinity, alignment: .leading)
    }
    .frame(width: 520, height: 620)
    .background(StrandPalette.surfaceBase)
    .preferredColorScheme(.dark)
}
#endif
