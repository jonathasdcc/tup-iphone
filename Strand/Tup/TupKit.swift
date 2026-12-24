import StrandDesign
import SwiftUI
import WhoopStore

// The Tup look: type, icons, words and the small pieces every main screen is built from.
// Twin of the Android files Theme.kt (NoopType), TuupStyle.kt, TuupCharts.kt and HeroGauges.kt.

typealias Palette = StrandPalette

// MARK: - Words

/// A string of the Tup table by its Android name, with its arguments in place.
func T(_ key: String, _ args: CVarArg...) -> String {
    let format = Bundle.main.localizedString(forKey: key, value: key, table: "Tup")
    return args.isEmpty ? format : String(format: format, locale: AppLanguage.activeLocale, arguments: args)
}

extension String {
    var upperFirst: String { prefix(1).uppercased() + dropFirst() }
}

func oneDecimal(_ v: Double) -> String { String(format: "%.1f", locale: AppLanguage.activeLocale, v) }

/// 444 minutes as "7h24".
func spanText(_ minutes: Double) -> String {
    let m = max(0, Int(minutes.rounded()))
    return "\(m / 60)h" + String(format: "%02d", m % 60)
}

/// "16 min", or "1h05" from an hour on.
func spanShort(_ minutes: Int) -> String { minutes < 60 ? "\(minutes) min" : spanText(Double(minutes)) }

/// The minutes awake between two times of a night, so that the times and the hours slept add up on screen.
func awakeMinutes(_ from: Int, _ to: Int, _ asleepMin: Double?) -> Int? {
    guard let slept = asleepMin.map({ Int($0.rounded()) }), slept > 0 else { return nil }
    let awake = to / 60 - from / 60 - slept
    return awake > 0 ? awake : nil
}

/// Time really asleep in a nap, the figure that counts toward the sleep debt; its span where nothing was staged.
@MainActor func napAsleepMinutes(_ nap: CachedSleepSession) -> Double {
    let slept = SleepView.decodedAsleepMinutes(nap.stagesJSON, effectiveStartTs: nap.effectiveStartTs)
    return slept > 0 ? slept : Double(nap.endTs - nap.effectiveStartTs) / 60
}

func clockOf(_ sec: Int) -> String {
    let c = Calendar.current.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: TimeInterval(sec)))
    return "\(c.hour ?? 0):" + String(format: "%02d", c.minute ?? 0)
}

func zoneClock(_ minutes: Double) -> String {
    let s = Int(minutes * 60)
    return s >= 3600 ? String(format: "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60) : String(format: "%d:%02d", s / 60, s % 60)
}

// MARK: - Type

struct NT {
    var size: CGFloat
    var weight: Font.Weight = .regular
    var tracking: CGFloat = 0
    var tabular = false

    static let title1 = NT(size: 24, weight: .semibold, tracking: -0.3)
    static let title2 = NT(size: 18, weight: .semibold, tracking: -0.15)
    static let headline = NT(size: 15.5, weight: .semibold)
    static let body = NT(size: 15)
    static let subhead = NT(size: 14)
    static let caption = NT(size: 12)
    static let footnote = NT(size: 12)
    static let overline = NT(size: 13, weight: .medium)
    static let bodyNumber = NT(size: 15, weight: .medium, tabular: true)
    static let captionNumber = NT(size: 12, weight: .medium, tabular: true)
    static func number(_ size: CGFloat, _ weight: Font.Weight = .semibold) -> NT {
        NT(size: size, weight: weight, tracking: size >= 20 ? -size * 0.02 : 0, tabular: true)
    }

    func bold(_ w: Font.Weight = .semibold) -> NT { var c = self; c.weight = w; return c }
    func scaled(_ f: CGFloat) -> NT { var c = self; c.size *= f; return c }
    func sized(_ p: CGFloat) -> NT { var c = self; c.size = p; return c }
    var font: Font { tabular ? StrandFont.sans(size, weight).monospacedDigit() : StrandFont.sans(size, weight) }
}

extension Text {
    func nt(_ s: NT, _ color: Color = Palette.textPrimary) -> Text {
        font(s.font).tracking(s.tracking).foregroundColor(color)
    }
}

// MARK: - Measures

enum TM {
    static let cardRadius: CGFloat = 18
    static let cardPadding: CGFloat = 16
    static let gap: CGFloat = 12
    static let screenPadding: CGFloat = 18
    static let sectionGap: CGFloat = 24
}

// MARK: - Icons

/// One of the app's line icons, by the name it has in the "TupIcons" catalogue.
struct TIcon: View {
    let name: String
    var size: CGFloat = 24
    var color: Color = Palette.textPrimary
    init(_ name: String, _ size: CGFloat = 24, _ color: Color = Palette.textPrimary) {
        self.name = name; self.size = size; self.color = color
    }
    var body: some View {
        Image("tup_" + name).renderingMode(.template).resizable().scaledToFit()
            .frame(width: size, height: size).foregroundStyle(color).accessibilityHidden(true)
    }
}

// MARK: - Motion

@MainActor var poseStill: Bool { NoopMotionState.shared.poseStill(UIAccessibility.isReduceMotionEnabled) }

extension Animation {
    /// Compose's FastOutSlowInEasing.
    static func fastOutSlowIn(_ ms: Double, delay: Double = 0) -> Animation {
        .timingCurve(0.4, 0, 0.2, 1, duration: ms / 1000).delay(delay / 1000)
    }
}

/// Hands its content a value that runs from 0 to 1 once, when the piece first appears.
struct Reveal<Content: View>: View {
    var ms: Double = 900
    var delay: Double = 0
    @ViewBuilder let content: (CGFloat) -> Content
    @State private var t: CGFloat = 0
    var body: some View {
        Animated(value: t, content: content)
            .onAppear {
                guard t == 0 else { return }
                if poseStill { t = 1 } else { withAnimation(.fastOutSlowIn(ms, delay: delay)) { t = 1 } }
            }
    }
}

/// Re-draws its content on every frame between two values of `value`.
struct Animated<Content: View>: View, Animatable {
    var value: CGFloat
    @ViewBuilder let content: (CGFloat) -> Content
    var animatableData: CGFloat { get { value } set { value = newValue } }
    var body: some View { content(value) }
}

/// A slow 0 to 1 loop for "now" markers; 0 when motion is off.
struct Pulse<Content: View>: View {
    var ms: Double = 1800
    var on = true
    @ViewBuilder let content: (CGFloat) -> Content
    var body: some View {
        if on && !poseStill {
            TimelineView(.animation(minimumInterval: 1 / 30)) { c in
                let s = c.date.timeIntervalSinceReferenceDate * 1000
                content(CGFloat(s.truncatingRemainder(dividingBy: ms) / ms))
            }
        } else { content(0) }
    }
}

/// The press feel of every tappable card.
struct TupPress: ButtonStyle {
    func makeBody(configuration: Configuration) -> some View {
        configuration.label
            .scaleEffect(configuration.isPressed ? 0.975 : 1)
            .opacity(configuration.isPressed ? 0.86 : 1)
            .animation(.easeOut(duration: 0.16), value: configuration.isPressed)
    }
}

// MARK: - Card pieces

/// The one card: flat, rounded, no border on the dark themes.
struct TCard<Content: View>: View {
    var padding: CGFloat = TM.cardPadding
    @ViewBuilder let content: () -> Content
    var body: some View {
        VStack(alignment: .leading, spacing: 0, content: content)
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(padding)
            .background(NoopPanelSurface(cornerRadius: TM.cardRadius))
            .contentShape(Rectangle())
    }
}

/// A card that answers to a tap, when it has one.
struct TapCard<Content: View>: View {
    let onTap: (() -> Void)?
    var fill = false
    @ViewBuilder let content: () -> Content
    init(_ onTap: (() -> Void)?, fill: Bool = false, @ViewBuilder content: @escaping () -> Content) {
        self.onTap = onTap; self.fill = fill; self.content = content
    }
    private var card: some View {
        VStack(alignment: .leading, spacing: 0, content: content)
            .frame(maxWidth: .infinity, maxHeight: fill ? .infinity : nil, alignment: .topLeading)
            .padding(TM.cardPadding)
            .background(NoopPanelSurface(cornerRadius: TM.cardRadius))
            .contentShape(Rectangle())
    }
    var body: some View {
        if let onTap { Button(action: onTap) { card }.buttonStyle(TupPress()) } else { card }
    }
}

/// First line of a card: optional icon, title, and whatever sits on the right.
struct CardHead<Trailing: View>: View {
    let title: String
    var icon: String?
    var tint: Color
    @ViewBuilder let trailing: () -> Trailing
    init(_ title: String, _ icon: String? = nil, _ tint: Color = Palette.textSecondary, @ViewBuilder trailing: @escaping () -> Trailing) {
        self.title = title; self.icon = icon; self.tint = tint; self.trailing = trailing
    }
    var body: some View {
        HStack(spacing: 0) {
            if let icon { TIcon(icon, 18, tint).padding(.trailing, 9) }
            Text(title).nt(.headline).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
            trailing()
        }
    }
}

extension CardHead where Trailing == EmptyView {
    init(_ title: String, _ icon: String? = nil, _ tint: Color = Palette.textSecondary) { self.init(title, icon, tint) { EmptyView() } }
}

struct Note: View {
    let text: String
    var color: Color = Palette.textSecondary
    init(_ text: String, _ color: Color = Palette.textSecondary) { self.text = text; self.color = color }
    var body: some View { Text(text).nt(.subhead, color).lineLimit(1) }
}

/// A number with its unit small beside it. Words standing in for a number still to come are small.
struct ValueUnit: View {
    let value: String
    var unit = ""
    var size: CGFloat = 19
    var color: Color = Palette.textPrimary
    init(_ value: String, _ unit: String = "", _ size: CGFloat = 19, _ color: Color = Palette.textPrimary) {
        self.value = value; self.unit = unit; self.size = size; self.color = color
    }
    var body: some View {
        if value.first?.isLetter == true { Note(value) } else {
            HStack(alignment: .firstTextBaseline, spacing: 0) {
                Text(value).nt(.number(size), color).lineLimit(1)
                if !unit.isEmpty { Text(" \(unit)").nt(.caption, Palette.textSecondary).lineLimit(1) }
            }.fixedSize()
        }
    }
}

struct RowLine: View { var body: some View { Rectangle().fill(Palette.hairline).frame(height: 1) } }

struct Chevron: View { var body: some View { TIcon("KeyboardArrowRight", 18, Palette.textTertiary) } }

/// Coloured glyph on a dark tile of the same hue: the list icon.
struct TileIcon: View {
    let icon: String
    let color: Color
    var size: CGFloat = 32
    init(_ icon: String, _ color: Color, _ size: CGFloat = 32) { self.icon = icon; self.color = color; self.size = size }
    var body: some View {
        TIcon(icon, size * 0.56, color).frame(width: size, height: size)
            .background(RoundedRectangle(cornerRadius: size * 0.28).fill(color.opacity(0.2)))
    }
}

/// The filled action of a full-screen moment.
struct PrimaryPill: View {
    let text: String
    var fill: Color = Palette.accent
    var ink: Color = Palette.surfaceBase
    let action: () -> Void
    @Environment(\.isEnabled) private var enabled
    init(_ text: String, fill: Color = Palette.accent, ink: Color = Palette.surfaceBase, action: @escaping () -> Void) {
        self.text = text; self.fill = fill; self.ink = ink; self.action = action
    }
    var body: some View {
        Button(action: action) {
            Text(text).nt(.headline, ink).lineLimit(1).padding(.horizontal, 20)
                .frame(maxWidth: .infinity).frame(height: 52)
                .background(RoundedRectangle(cornerRadius: 14).fill(fill))
        }.buttonStyle(TupPress()).opacity(enabled ? 1 : 0.45)
    }
}

/// Explanations stay off the screen until asked for: a small circle that opens or closes them.
struct InfoButton: View {
    let open: Bool
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            TIcon("InfoOutline", 21, open ? Palette.accent : Palette.textSecondary).frame(width: 44, height: 44).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityLabel(T("apple_more_info"))
    }
}

struct Legend: View {
    let name: String
    let color: Color
    var start: CGFloat = 9
    init(_ name: String, _ color: Color, start: CGFloat = 9) { self.name = name; self.color = color; self.start = start }
    var body: some View {
        HStack(spacing: 5) {
            Circle().fill(color).frame(width: 7, height: 7)
            Text(name).nt(NT.caption.scaled(0.92), Palette.textSecondary).lineLimit(1)
        }.fixedSize().padding(.leading, start)
    }
}

/// The segmented control of the app: the chosen one on a lighter tile. A segment that is not `enabled` stays
/// in sight, dimmed.
struct TupSegments<Item: Hashable>: View {
    let items: [Item]
    let selection: Item
    let label: (Item) -> String
    var enabled: (Item) -> Bool = { _ in true }
    let onSelect: (Item) -> Void
    init(_ items: [Item], _ selection: Item, label: @escaping (Item) -> String, enabled: @escaping (Item) -> Bool = { _ in true }, onSelect: @escaping (Item) -> Void) {
        self.items = items; self.selection = selection; self.label = label; self.enabled = enabled; self.onSelect = onSelect
    }
    var body: some View {
        HStack(spacing: 4) {
            ForEach(items, id: \.self) { it in
                let on = it == selection
                Button { onSelect(it) } label: {
                    Text(label(it)).nt(.captionNumber, on ? Palette.textPrimary : enabled(it) ? Palette.textSecondary : Palette.textTertiary.opacity(0.45))
                        .lineLimit(1).minimumScaleFactor(0.8).padding(.horizontal, 4)
                        .frame(maxWidth: .infinity, maxHeight: .infinity)
                        .background(RoundedRectangle(cornerRadius: 10).fill(on ? Color(light: "#FFFFFF", dark: "#3A3F4B") : .clear))
                        .contentShape(Rectangle())
                }.buttonStyle(.plain).disabled(!enabled(it)).accessibilityAddTraits(on ? .isSelected : [])
            }
        }
        .padding(4).frame(height: 42).background(RoundedRectangle(cornerRadius: 13).fill(Palette.surfaceInset))
    }
}

/// A row whose children share the width left over by their `weight`, as Compose rows do.
struct WRow: Layout {
    var spacing: CGFloat = 0
    var align: VerticalAlignment = .center

    private func widths(_ width: CGFloat?, _ subviews: Subviews) -> [CGFloat] {
        let natural = subviews.map { $0.sizeThatFits(.unspecified).width }
        guard let width else { return natural }
        let gaps = spacing * CGFloat(max(0, subviews.count - 1))
        var fixed: CGFloat = 0
        var out = natural
        for i in subviews.indices where subviews[i][Weight.self] == 0 {
            out[i] = min(natural[i], max(0, width - gaps - fixed))
            fixed += out[i]
        }
        let total = subviews.reduce(0) { $0 + $1[Weight.self] }
        if total > 0 {
            let left = max(0, width - gaps - fixed)
            for i in subviews.indices where subviews[i][Weight.self] > 0 { out[i] = left * subviews[i][Weight.self] / total }
        }
        return out
    }
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        let w = widths(proposal.width.flatMap { $0.isFinite ? $0 : nil }, subviews)
        let tall = zip(subviews, w).map { $0.sizeThatFits(ProposedViewSize(width: $1, height: nil)).height }.max() ?? 0
        return CGSize(width: w.reduce(0, +) + spacing * CGFloat(max(0, w.count - 1)), height: tall)
    }
    func placeSubviews(in bounds: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        var x = bounds.minX
        for (v, w) in zip(subviews, widths(bounds.width, subviews)) {
            let anchor: UnitPoint = align == .top ? .topLeading : align == .bottom ? .bottomLeading : .leading
            let y = align == .top ? bounds.minY : align == .bottom ? bounds.maxY : bounds.midY
            v.place(at: CGPoint(x: x, y: y), anchor: anchor, proposal: ProposedViewSize(width: w, height: nil))
            x += w + spacing
        }
    }
    struct Weight: LayoutValueKey { static let defaultValue: CGFloat = 0 }
}

extension View {
    /// Its share of the free width inside a `WRow`.
    func weight(_ w: CGFloat = 1, _ alignment: Alignment = .leading) -> some View {
        frame(maxWidth: .infinity, alignment: alignment).layoutValue(key: WRow.Weight.self, value: w)
    }
}

// MARK: - Trend against your usual

enum Trend { case up, down, flat }

/// Last value of `series` against the mean of the ones before it; flat within `tolerance` of it.
func trendOf(_ series: [Double], tolerance: Double = 0.03) -> Trend? {
    if series.count < 4 { return nil }
    let base = series.dropLast().reduce(0, +) / Double(series.count - 1)
    if base == 0 { return nil }
    let d = (series[series.count - 1] - base) / abs(base)
    return d > tolerance ? .up : d < -tolerance ? .down : .flat
}

struct TrendGlyph: View {
    let trend: Trend?
    let color: Color
    var body: some View {
        Canvas { ctx, size in
            let c = size.width / 2
            var p = Path()
            switch trend {
            case .up, .down:
                let tip: CGFloat = trend == .up ? 0.9 : size.height - 0.9
                let tail = size.height - tip
                let dy = trend == .up ? c * 0.85 : -c * 0.85
                p.move(to: CGPoint(x: c, y: tail)); p.addLine(to: CGPoint(x: c, y: tip))
                p.move(to: CGPoint(x: c * 0.2, y: tip + dy)); p.addLine(to: CGPoint(x: c, y: tip)); p.addLine(to: CGPoint(x: c * 1.8, y: tip + dy))
            case .flat:
                p.move(to: CGPoint(x: c * 0.3, y: c)); p.addLine(to: CGPoint(x: c * 1.7, y: c))
            case nil: return
            }
            ctx.stroke(p, with: .color(color), style: StrokeStyle(lineWidth: 1.8, lineCap: .round, lineJoin: .round))
        }.frame(width: 12, height: 12).accessibilityHidden(true)
    }
}

// MARK: - Lines

func smoothPath(_ points: [CGPoint]) -> Path {
    Path { path in
        for (i, p) in points.enumerated() {
            if i == 0 { path.move(to: p) } else {
                let q = points[i - 1]
                let m = (q.x + p.x) / 2
                path.addCurve(to: p, control1: CGPoint(x: m, y: q.y), control2: CGPoint(x: m, y: p.y))
            }
        }
    }
}

func dot(_ c: CGPoint, _ r: CGFloat) -> Path { Path(ellipseIn: CGRect(x: c.x - r, y: c.y - r, width: r * 2, height: r * 2)) }

func capsule(_ x: CGFloat, _ y: CGFloat, _ w: CGFloat, _ h: CGFloat, _ r: CGFloat) -> Path {
    Path(roundedRect: CGRect(x: x, y: y, width: max(0, w), height: max(0, h)), cornerRadius: min(r, max(0, w) / 2, max(0, h) / 2))
}

/// A line with a dot on its newest point. Draws itself from left to right.
struct MiniLine: View {
    let values: [Double]
    let color: Color
    var stroke: CGFloat = 2
    init(_ values: [Double], _ color: Color, stroke: CGFloat = 2) { self.values = values; self.color = color; self.stroke = stroke }
    var body: some View {
        Reveal(ms: 1000) { t in
            Canvas { ctx, size in
                guard values.count >= 2, let lo = values.min(), let hi = values.max() else { return }
                let r = stroke * 1.6
                let span = hi > lo ? hi - lo : 1
                let h = size.height - r * 2
                let pts = values.enumerated().map { i, v in
                    CGPoint(x: r + (size.width - r * 2) * CGFloat(i) / CGFloat(values.count - 1),
                            y: hi == lo ? size.height / 2 : r + h * (1 - CGFloat((v - lo) / span)))
                }
                ctx.drawLayer { l in
                    l.clip(to: Path(CGRect(x: 0, y: -4, width: size.width * t + 1, height: size.height + 8)))
                    l.stroke(smoothPath(pts), with: .color(color), style: StrokeStyle(lineWidth: stroke, lineCap: .round, lineJoin: .round))
                }
                if t > 0.97 { ctx.fill(dot(pts[pts.count - 1], r), with: .color(color)) }
            }
        }.accessibilityHidden(true)
    }
}

/// Where a value sits on a scale: the pale stretch is the usual range, the dot is today.
struct RangeBar: View {
    let at: CGFloat
    var usual: ClosedRange<CGFloat> = 0.33...0.67
    let color: Color
    var body: some View {
        Reveal(ms: 800) { t in
            Canvas { ctx, size in
                let h: CGFloat = 5
                let y = (size.height - h) / 2
                ctx.fill(capsule(0, y, size.width, h, h / 2), with: .color(Palette.surfaceInset))
                ctx.fill(capsule(size.width * usual.lowerBound, y, size.width * (usual.upperBound - usual.lowerBound), h, h / 2), with: .color(Palette.hairlineStrong))
                let d = size.height / 2
                let x = d + (size.width - d * 2) * (0.5 + (min(1, max(0, at)) - 0.5) * t)
                ctx.fill(dot(CGPoint(x: x, y: d), d), with: .color(color))
            }
        }.frame(height: 10).accessibilityHidden(true)
    }
}

/// A plain progress line, track included, growing on entry.
struct FillBar: View {
    let fraction: CGFloat
    let color: Color
    var height: CGFloat = 7
    var track: Color = Palette.surfaceInset
    init(_ fraction: Double, _ color: Color, height: CGFloat = 7, track: Color = Palette.surfaceInset) {
        self.fraction = CGFloat(min(1, max(0, fraction.isFinite ? fraction : 0))); self.color = color; self.height = height; self.track = track
    }
    var body: some View {
        Reveal { t in
            Canvas { ctx, size in
                ctx.fill(capsule(0, 0, size.width, size.height, size.height / 2), with: .color(track))
                let f = fraction * t
                if f > 0 { ctx.fill(capsule(0, 0, max(size.height, size.width * f), size.height, size.height / 2), with: .color(color)) }
            }
        }.frame(maxWidth: .infinity).frame(height: height).accessibilityHidden(true)
    }
}

// MARK: - Bars

struct WeekBar { let label: String; let value: Double?; let text: String?; let color: Color; let today: Bool }

private struct DayLetter: View {
    let label: String
    let today: Bool
    var body: some View { Text(label).nt(NT.caption.bold(today ? .bold : .regular), today ? Palette.textPrimary : Palette.textSecondary) }
}

/// Seven columns, one per day, the newest at full strength. `max` fixes the scale when it has one.
struct WeekColumns: View {
    let bars: [WeekBar]
    var max: Double?
    var height: CGFloat = 74
    var body: some View {
        let top = Swift.max(max ?? bars.compactMap(\.value).max() ?? 1, 1e-9)
        Reveal(ms: 800) { t in
            HStack(spacing: 0) {
                ForEach(Array(bars.enumerated()), id: \.offset) { _, b in
                    VStack(spacing: 8) {
                        Text(b.text ?? "\u{2013}").nt(.captionNumber, b.today ? Palette.textPrimary : Palette.textSecondary).lineLimit(1).minimumScaleFactor(0.8)
                        let f = CGFloat(min(1, Swift.max(0, (b.value ?? 0) / top))) * t
                        RoundedRectangle(cornerRadius: 6)
                            .fill(b.value == nil ? Palette.surfaceInset : b.today ? b.color : b.color.opacity(0.5))
                            .frame(width: 24, height: Swift.max(4, height * f)).frame(height: height, alignment: .bottom)
                        DayLetter(label: b.label, today: b.today)
                    }.frame(maxWidth: .infinity)
                }
            }
        }
    }
}

struct WeekTriple { let label: String; let parts: [(Double?, Color)]; let today: Bool }

/// Three thin bars a day, all on a 0 to 100 scale.
struct WeekTriples: View {
    let days: [WeekTriple]
    var height: CGFloat = 64
    var body: some View {
        Reveal { t in
            HStack(spacing: 0) {
                ForEach(Array(days.enumerated()), id: \.offset) { _, d in
                    VStack(spacing: 8) {
                        HStack(alignment: .bottom, spacing: 3) {
                            ForEach(Array(d.parts.enumerated()), id: \.offset) { _, p in
                                let f = CGFloat(min(1, max(0, (p.0 ?? 0) / 100))) * t
                                RoundedRectangle(cornerRadius: 3)
                                    .fill(p.0 == nil ? Palette.surfaceInset : d.today ? p.1 : p.1.opacity(0.5))
                                    .frame(width: 7, height: max(3, height * f))
                            }
                        }.frame(height: height, alignment: .bottom)
                        DayLetter(label: d.label, today: d.today)
                    }.frame(maxWidth: .infinity)
                }
            }
        }
    }
}

/// Time in each heart zone, hardest first, longest bar full width. `minutes` is zone 1 to 5.
struct ZoneBars: View {
    let minutes: [Double]
    var body: some View {
        let colors = [Palette.zone1, Palette.zone2, Palette.zone3, Palette.zone4, Palette.zone5]
        let top = max(minutes.max() ?? 0, 0.01)
        VStack(spacing: 12) {
            ForEach((0...4).reversed(), id: \.self) { z in
                let m = z < minutes.count ? minutes[z] : 0
                HStack(spacing: 0) {
                    Text("\(z + 1)").nt(NT.captionNumber.bold(.bold), Color(hex: "#0B0C0F")).frame(width: 22, height: 22)
                        .background(RoundedRectangle(cornerRadius: 6).fill(colors[z]))
                    FillBar(m / top, colors[z]).padding(.horizontal, 12)
                    Text(zoneClock(m)).nt(.bodyNumber).frame(width: 60, alignment: .trailing)
                }
            }
        }
    }
}

// MARK: - A day on a line

struct DayBlock { let start: Int; var end: Int; let color: Color }

/// Midnight to midnight with sleep and workouts laid on it, and a breathing dot at the present.
struct DayLine: View {
    let dayStart: Int
    let blocks: [DayBlock]
    let now: Int?
    var picked: Int?
    var under: [DayBlock] = []
    var body: some View {
        let ball = picked ?? now
        let at = CGFloat((ball ?? dayStart) - dayStart) / 86_400
        Reveal { t in
            Pulse(on: now != nil && picked == nil) { pulse in
                Animated(value: at) { at in
                    Canvas { ctx, size in
                        let h: CGFloat = 8
                        let y = (size.height - h) / 2
                        func x(_ s: Int) -> CGFloat { size.width * min(1, max(0, CGFloat(s - dayStart) / 86_400)) }
                        let track = capsule(0, y, size.width, h, h / 2)
                        ctx.fill(track, with: .color(Palette.surfaceInset))
                        ctx.drawLayer { l in
                            l.clip(to: track)
                            for b in under { l.fill(Path(CGRect(x: x(b.start), y: y, width: (x(b.end) - x(b.start)) * t, height: h)), with: .color(b.color)) }
                        }
                        for b in blocks where b.end > dayStart {
                            let a = x(b.start)
                            ctx.fill(capsule(min(a, size.width - h), y, max(h, (x(b.end) - a) * t), h, h / 2), with: .color(b.color))
                        }
                        if ball != nil {
                            let half = size.height / 2
                            let c = CGPoint(x: min(size.width - half, max(half, size.width * at)), y: half)
                            let g: CGFloat = picked != nil ? 2 : 0
                            ctx.fill(dot(c, half * (picked != nil ? 1.3 : 0.6 + 0.4 * pulse)), with: .color(Palette.textPrimary.opacity(picked != nil ? 0.18 : 0.30 * (1 - pulse))))
                            ctx.fill(dot(c, 7 + g), with: .color(Palette.textPrimary))
                            ctx.fill(dot(c, 5 + g), with: .color(Palette.surfaceRaised))
                            ctx.fill(dot(c, 3.5 + g), with: .color(Palette.textPrimary))
                        }
                    }
                }.animation(picked != nil ? .interactiveSpring(response: 0.12) : .fastOutSlowIn(420), value: at)
            }
        }.frame(height: 22).accessibilityHidden(true)
    }
}

struct AxisLabels: View {
    let labels: [String]
    init(_ labels: [String]) { self.labels = labels }
    var body: some View {
        HStack(spacing: 0) {
            ForEach(Array(labels.enumerated()), id: \.offset) { i, l in
                if i > 0 { Spacer(minLength: 0) }
                Text(l).nt(NT.caption.scaled(0.92), Palette.textSecondary)
            }
        }
    }
}

/// 0h, 6h, 12h, 18h, 24h under anything that spans a whole day.
struct DayHours: View { var body: some View { AxisLabels(["0h", "6h", "12h", "18h", "24h"]) } }

let heartBucketSeconds = 300

func hasHeartGap(_ ts: [Int]) -> Bool { zip(ts, ts.dropFirst()).contains { $1 - $0 > heartBucketSeconds } }

struct HeartAt { let bpm: Double; let estimated: Bool }

/// Heart rate over the day: filled line, dot on the newest reading. x is the real clock position.
struct DayHeartChart: View {
    let points: [(ts: Int, bpm: Double)]
    let dayStart: Int
    let color: Color
    let live: Bool
    var height: CGFloat = 76
    var picked: (at: Int, heart: HeartAt?)?
    var body: some View {
        Reveal(ms: 1200) { t in
            Pulse(on: live) { pulse in
                Canvas { ctx, size in draw(&ctx, size, t, pulse) }
            }
        }.frame(height: height).accessibilityHidden(true)
    }

    private func draw(_ ctx: inout GraphicsContext, _ size: CGSize, _ t: CGFloat, _ pulse: CGFloat) {
        for f in [CGFloat(0), 0.5, 1] {
            ctx.fill(Path(CGRect(x: 0, y: (size.height - 1) * f, width: size.width, height: 1)), with: .color(Palette.hairline))
        }
        guard points.count >= 2 else { return }
        let lo = (points.map(\.bpm).min() ?? 0) - 8
        let hi = max((points.map(\.bpm).max() ?? 0) + 4, lo + 30)
        func y(_ v: Double) -> CGFloat { size.height * (1 - CGFloat((v - lo) / (hi - lo))) }
        let pts = points.map { CGPoint(x: size.width * min(1, max(0, CGFloat($0.ts - dayStart) / 86_400)), y: y($0.bpm)) }
        ctx.drawLayer { l in
            l.clip(to: Path(CGRect(x: 0, y: 0, width: size.width * t + 1, height: size.height)))
            var from = 0
            for i in 1...pts.count where i == pts.count || points[i].ts - points[i - 1].ts > heartBucketSeconds {
                if i < pts.count { drawEstimate(&l, pts[i - 1], pts[i], 0.9, bottom: size.height) }
                let part = Array(pts[from..<i])
                if part.count == 1 { l.fill(dot(part[0], 0.9), with: .color(color)) } else {
                    let line = smoothPath(part)
                    var area = line
                    area.addLine(to: CGPoint(x: part[part.count - 1].x, y: size.height))
                    area.addLine(to: CGPoint(x: part[0].x, y: size.height))
                    area.closeSubpath()
                    l.fill(area, with: .color(color.opacity(0.18)))
                    l.stroke(line, with: .color(color), style: StrokeStyle(lineWidth: 1.1, lineCap: .round, lineJoin: .round))
                }
                from = i
            }
        }
        if let picked {
            let x = size.width * min(1, max(0, CGFloat(picked.at - dayStart) / 86_400))
            ctx.fill(Path(CGRect(x: x - 0.5, y: 0, width: 1, height: size.height)), with: .color(Palette.textPrimary))
            if let h = picked.heart {
                let c = CGPoint(x: x, y: y(h.bpm))
                ctx.fill(dot(c, 6), with: .color(Palette.textPrimary))
                ctx.fill(dot(c, 4), with: .color(h.estimated ? Palette.metricCyan : color))
            }
        } else if t > 0.97, let last = pts.last {
            if live { ctx.fill(dot(last, 2.5 * (1 + 1.6 * pulse)), with: .color(color.opacity(0.4 * (1 - pulse)))) }
            ctx.fill(dot(last, 2.5), with: .color(color))
        }
    }
}

/// The straight dashed join across a silence, with a pale fill down to `bottom`, in the estimate's blue.
func drawEstimate(_ ctx: inout GraphicsContext, _ a: CGPoint, _ b: CGPoint, _ width: CGFloat, bottom: CGFloat) {
    ctx.fill(Path { $0.move(to: CGPoint(x: a.x, y: bottom)); $0.addLine(to: a); $0.addLine(to: b); $0.addLine(to: CGPoint(x: b.x, y: bottom)); $0.closeSubpath() },
             with: .color(Palette.metricCyan.opacity(0.08)))
    ctx.stroke(Path { $0.move(to: a); $0.addLine(to: b) }, with: .color(Palette.metricCyan),
               style: StrokeStyle(lineWidth: width, lineCap: .round, dash: [width * 3, width * 3]))
}

// MARK: - Reading a day with a finger

/// Moves a moment of the day with the finger, and lets go of it 2.5 seconds after the finger leaves.
struct DayScrub: ViewModifier {
    @Binding var at: Int?
    let dayStart: Int
    let until: Int
    var inset: CGFloat = 0
    var taps = true
    @State private var width: CGFloat = 1
    @State private var held = false
    @State private var release: Task<Void, Never>?

    private func read(_ x: CGFloat) {
        let w = width - 2 * inset
        let f = w <= 0 ? 0 : min(1, max(0, (x - inset) / w))
        at = min(dayStart + Int(86_400 * f), max(until, dayStart))
        release?.cancel()
    }
    private func let_go() {
        held = false
        release?.cancel()
        release = Task { @MainActor in
            try? await Task.sleep(nanoseconds: 2_500_000_000)
            if !Task.isCancelled { at = nil }
        }
    }
    func body(content: Content) -> some View {
        content
            .background(GeometryReader { g in Color.clear.onAppear { width = g.size.width }.onChange(of: g.size.width) { _, w in width = w } })
            .contentShape(Rectangle())
            .highPriorityGesture(DragGesture(minimumDistance: 12).onChanged { v in
                if !held { guard abs(v.translation.width) > abs(v.translation.height) else { return }; held = true }
                read(v.location.x)
            }.onEnded { _ in let_go() })
            .modifier(TapReads(on: taps) { x in read(x); let_go() })
    }
}

private struct TapReads: ViewModifier {
    let on: Bool
    let read: (CGFloat) -> Void
    func body(content: Content) -> some View {
        if on { content.onTapGesture { p in read(p.x) } } else { content }
    }
}

// MARK: - Rows

/// One line of the panel: icon, name, its recent line, the number and which way it went.
struct PanelRow: View {
    let icon: String
    let name: String
    let value: String
    let unit: String
    let series: [Double]
    let trend: Trend?
    let color: Color
    var caption: String?
    let onTap: (() -> Void)?
    var body: some View {
        let row = HStack(spacing: 0) {
            TIcon(icon, 17, Palette.textSecondary).padding(.trailing, 11)
            VStack(alignment: .leading, spacing: 0) {
                Text(name).nt(NT.body.bold(.medium)).lineLimit(1)
                if let caption { Text(caption).nt(.caption, Palette.textTertiary).lineLimit(1) }
            }.frame(maxWidth: .infinity, alignment: .leading)
            MiniLine(Array(series.suffix(14)), color).frame(width: 64, height: 20)
            ValueUnit(value, unit).frame(width: 92, alignment: .trailing).padding(.leading, 10)
            TrendGlyph(trend: trend, color: color).padding(.leading, 10)
        }.padding(.vertical, 6).frame(minHeight: 46).contentShape(Rectangle())
        if let onTap { Button(action: onTap) { row }.buttonStyle(.plain) } else { row }
    }
}

/// A coloured chip with an icon and a number, the head of a sleep or workout row.
struct EventRow: View {
    let icon: String
    let value: String
    let color: Color
    let name: String
    let detail: String
    var under: String? = nil
    let onTap: (() -> Void)?
    var body: some View {
        let row = HStack(spacing: 0) {
            HStack(spacing: 7) {
                TIcon(icon, 15, color)
                Text(value).nt(NT.bodyNumber.bold()).lineLimit(1).minimumScaleFactor(0.8)
            }.frame(width: 76, height: 32).background(RoundedRectangle(cornerRadius: 10).fill(color.opacity(0.2)))
            Text(name).nt(.body).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 12)
            VStack(alignment: .trailing, spacing: 0) {
                Note(detail)
                if let under { Text(under).nt(.subhead, Palette.textTertiary) }
            }.padding(.leading, 8).layoutPriority(1)
        }.padding(.vertical, 5).contentShape(Rectangle())
        if let onTap { Button(action: onTap) { row }.buttonStyle(.plain) } else { row }
    }
}

// MARK: - Gauges

/// An open arc that starts and ends at the bottom, with whatever it measures written inside.
struct ArcGauge<Content: View>: View {
    let fraction: Double
    let tint: Color
    var stroke: CGFloat = 12
    var ticks = false
    var target: ClosedRange<Double>?
    @ViewBuilder let content: () -> Content
    @State private var shown: CGFloat = 0

    init(_ fraction: Double, _ tint: Color, stroke: CGFloat = 12, ticks: Bool = false, target: ClosedRange<Double>? = nil, @ViewBuilder content: @escaping () -> Content) {
        self.fraction = fraction; self.tint = tint; self.stroke = stroke; self.ticks = ticks; self.target = target; self.content = content
    }
    private var goal: CGFloat { CGFloat(min(1, max(0, fraction))) }
    private func grow() {
        if poseStill { shown = goal } else { withAnimation(.fastOutSlowIn(950)) { shown = goal } }
    }
    var body: some View {
        ZStack {
            Animated(value: shown) { f in
                Canvas { ctx, size in
                    let w = stroke
                    let r = (min(size.width, size.height) - w) / 2
                    let mid = CGPoint(x: size.width / 2, y: size.height / 2)
                    func arc(_ a: CGFloat, _ b: CGFloat) -> Path {
                        Path { $0.addArc(center: mid, radius: r, startAngle: .degrees(135 + 270 * a), endAngle: .degrees(135 + 270 * b), clockwise: false) }
                    }
                    func at(_ s: CGFloat, _ radius: CGFloat) -> CGPoint {
                        let a = (135 + 270 * s) * .pi / 180
                        return CGPoint(x: mid.x + radius * cos(a), y: mid.y + radius * sin(a))
                    }
                    let cap = StrokeStyle(lineWidth: w, lineCap: .round)
                    ctx.stroke(arc(0, 1), with: .color(Palette.surfaceInset), style: cap)
                    if let target {
                        ctx.stroke(arc(CGFloat(target.lowerBound), CGFloat(target.upperBound)), with: .color(Palette.hairlineStrong), style: StrokeStyle(lineWidth: w))
                    }
                    if ticks {
                        for i in 0...30 {
                            let s = CGFloat(i) / 30
                            let o = r - w * 1.35
                            ctx.stroke(Path { $0.move(to: at(s, o)); $0.addLine(to: at(s, o - w * (i % 5 == 0 ? 0.55 : 0.3))) },
                                       with: .color(Palette.hairlineStrong), style: StrokeStyle(lineWidth: 1.5, lineCap: .round))
                        }
                    }
                    if f > 0.001 {
                        ctx.stroke(arc(0, f), with: .color(tint), style: cap)
                        ctx.fill(dot(at(f, r), w * (ticks ? 0.24 : 0.26)), with: .color(ticks ? Palette.surfaceBase : .white))
                    }
                }
            }
            content()
        }
        .onAppear(perform: grow)
        .onChange(of: fraction) { _, _ in grow() }
    }
}

/// A whole number that counts up to its value.
struct CountUp: View {
    let value: Double
    let style: NT
    var color: Color = Palette.textPrimary
    let format: (Double) -> String
    @State private var shown: CGFloat = 0
    init(_ value: Double, _ style: NT, _ color: Color = Palette.textPrimary, format: @escaping (Double) -> String = { "\(Int($0.rounded()))" }) {
        self.value = value; self.style = style; self.color = color; self.format = format
    }
    private func go() {
        if poseStill { shown = CGFloat(value) } else { withAnimation(.fastOutSlowIn(900)) { shown = CGFloat(value) } }
    }
    var body: some View {
        Animated(value: shown) { v in Text(format(Double(v))).nt(style, color).lineLimit(1) }
            .onAppear(perform: go).onChange(of: value) { _, _ in go() }
            .accessibilityElement().accessibilityLabel(format(value))
    }
}

// MARK: - Pages

/// Round back button in the app's own header.
struct TupBack: View {
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            TIcon("KeyboardArrowLeft", 24, Palette.textPrimary).frame(width: 44, height: 44, alignment: .leading).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityLabel(T("l10n_onboarding_screen_back_b52b36b7"))
    }
}

/// A page on the flat canvas with the app's header: back, title in the middle, and the day or an info button.
struct TupPage<Trailing: View, Content: View>: View {
    let title: String
    var back = true
    @ViewBuilder let trailing: () -> Trailing
    @ViewBuilder let content: () -> Content
    @Environment(\.dismiss) private var dismiss
    var body: some View {
        ScrollView {
            VStack(alignment: .leading, spacing: TM.gap) {
                ZStack {
                    Text(title).nt(NT.headline.scaled(1.08)).lineLimit(1).minimumScaleFactor(0.8).padding(.horizontal, Trailing.self == EmptyView.self ? 46 : 74)
                    HStack(spacing: 0) {
                        if back { TupBack { dismiss() } }
                        Spacer(minLength: 0)
                        trailing()
                    }
                }.frame(height: 44)
                content()
            }
            .padding(.horizontal, TM.screenPadding).padding(.top, 10).padding(.bottom, 28)
        }
        // A point of its own keeps the scroll out of the status bar, so nothing runs under the clock.
        .padding(.top, 1)
        .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
        .background(Palette.surfaceBase.ignoresSafeArea())
        .toolbar(.hidden, for: .navigationBar)
    }
}
