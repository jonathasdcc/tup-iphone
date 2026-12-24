import StrandAnalytics
import StrandDesign
import SwiftUI

// Small parts shared by Trends, Health, Stress and Live. Twin of the Android files ZoneBar.kt and TrendsPieces.kt.

let energyCyan = Color(hex: "#35D0E6")
let energyDeep = Color(hex: "#1D6F7C")
let medalGold = Color(hex: "#FFB52E")

// MARK: - Days in words

/// Midnight of a "yyyy-MM-dd" day on this phone's clock.
func dayDate(_ key: String) -> Date {
    let p = key.split(separator: "-").compactMap { Int($0) }
    guard p.count == 3, let d = Calendar.current.date(from: DateComponents(year: p[0], month: p[1], day: p[2])) else { return Date() }
    return Calendar.current.startOfDay(for: d)
}

func dayStartSec(_ key: String) -> Int { Int(dayDate(key).timeIntervalSince1970) }

private let formatters = NSCache<NSString, DateFormatter>()

private func dated(_ pattern: String, _ d: Date) -> String {
    let locale = AppLanguage.activeLocale
    let id = (pattern + locale.identifier) as NSString
    let f = formatters.object(forKey: id) ?? {
        let f = DateFormatter()
        f.locale = locale
        f.dateFormat = pattern
        formatters.setObject(f, forKey: id)
        return f
    }()
    return f.string(from: d).replacingOccurrences(of: ".", with: "")
}

/// "14 dez".
func dayAndMonth(_ key: String) -> String { dated("d MMM", dayDate(key)) }

/// "qui, 14 dez".
func weekdayAndDay(_ key: String) -> String { dated("EEE", dayDate(key)) + ", " + dayAndMonth(key) }

/// Name of a "yyyy-MM" month.
func monthName(_ month: String, short: Bool = false) -> String { dated(short ? "LLL" : "LLLL", dayDate(month + "-01")) }

/// The seven days ending at `day`, oldest first.
func weekEnding(_ day: String) -> [String] { (0...6).reversed().map { DayKey.shift(day, -$0) } }

// MARK: - Numbers in words

func whole(_ v: Double) -> Int { Int((v.isFinite ? v : 0).rounded()) }

func grouped(_ v: Double) -> String { whole(v).formatted(.number.locale(AppLanguage.activeLocale)) }

func signed(_ v: Double, _ text: (Double) -> String = { "\(whole($0))" }) -> String { (v < 0 ? "\u{2212}" : "+") + text(abs(v)) }

// MARK: - A bar in zones

/// A stretch of the bar, `share` of its width.
struct TZone { let share: CGFloat; let color: Color }

/// A number written under the bar, at `at` of its width.
struct ZoneMark { let at: CGFloat; let text: String }

/// `at` is where the dot sits, 0 to 1, or nil for a bar with nothing to say yet. The zone under the dot is bright and
/// the others are faint. `hint` goes in the widest free space under the bar. It draws only: the caller says it out loud.
struct ZoneBar: View {
    let zones: [TZone]
    let at: CGFloat?
    var marks: [ZoneMark] = []
    var hint: String?
    var thick: CGFloat = 10
    var body: some View {
        VStack(spacing: 4) {
            Reveal(ms: 800) { t in Canvas { ctx, size in draw(&ctx, size, t) } }.frame(height: thick + 10)
            if at != nil, !marks.isEmpty || hint != nil {
                MarksLayout(at: marks.map(\.at), hinted: hint != nil) {
                    ForEach(Array(marks.enumerated()), id: \.offset) { _, m in
                        VStack(spacing: 0) {
                            Rectangle().fill(Palette.textSecondary).frame(width: 2, height: 5)
                            Text(m.text).nt(NT.captionNumber.bold()).lineLimit(1).fixedSize()
                        }
                    }
                    if let hint { Text(hint).nt(.caption, Palette.textSecondary).lineLimit(1).fixedSize().padding(.top, 5) }
                }
            }
        }.accessibilityHidden(true)
    }

    private func draw(_ ctx: inout GraphicsContext, _ size: CGSize, _ t: CGFloat) {
        let y = (size.height - thick) / 2
        var from: CGFloat = 0
        var bright: Color?
        for (i, z) in zones.enumerated() {
            let to = from + z.share
            let last = i == zones.count - 1
            let mine = at.map { $0 >= from && ($0 < to || last) } ?? false
            if mine { bright = z.color }
            let a: CGFloat = i == 0 ? thick / 2 : 3
            let b: CGFloat = last ? thick / 2 : 3
            let left = size.width * from + (i == 0 ? 0 : 1)
            let right = size.width * to - (last ? 0 : 1)
            let shape = UnevenRoundedRectangle(topLeadingRadius: a, bottomLeadingRadius: a, bottomTrailingRadius: b, topTrailingRadius: b)
                .path(in: CGRect(x: left, y: y, width: max(0, right - left), height: thick))
            ctx.fill(shape, with: .color(at == nil ? Palette.surfaceInset : mine ? z.color : z.color.opacity(0.3)))
            from = to
        }
        guard let at else { return }
        let r = size.height / 2
        let c = CGPoint(x: min(size.width - r, max(r, size.width * (0.5 + (at - 0.5) * t))), y: r)
        ctx.fill(dot(c, r), with: .color(bright ?? Palette.textPrimary))
        ctx.fill(dot(c, r - 2), with: .color(Palette.surfaceRaised))
        ctx.fill(dot(c, r - 5), with: .color(Palette.textPrimary))
    }
}

/// The numbers under their place on the bar, and a hint in the widest stretch they leave free.
private struct MarksLayout: Layout {
    let at: [CGFloat]
    let hinted: Bool
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        CGSize(width: proposal.width ?? 0, height: subviews.map { $0.sizeThatFits(.unspecified).height }.max() ?? 0)
    }
    func placeSubviews(in b: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        let sizes = subviews.map { $0.sizeThatFits(.unspecified) }
        let xs = at.indices.map { min(max(0, b.width * at[$0] - sizes[$0].width / 2), max(0, b.width - sizes[$0].width)) }
        for i in at.indices { subviews[i].place(at: CGPoint(x: b.minX + xs[i], y: b.minY), anchor: .topLeading, proposal: .unspecified) }
        guard hinted, let p = subviews.last, let s = sizes.last else { return }
        // An outer stretch is hugged by its edge, an inner one centred.
        var best: (CGFloat, CGFloat) = (0, 0)
        var from: CGFloat = 0
        for i in 0...at.count {
            let to = i < at.count ? xs[i] : b.width
            if to - from > best.1 - best.0 { best = (from, to) }
            if i < at.count { from = xs[i] + sizes[i].width }
        }
        let x = best.0 == 0 && best.1 != b.width ? 0 : best.1 == b.width && best.0 != 0 ? b.width - s.width : (best.0 + best.1 - s.width) / 2
        // With very large letters there may be no room: better without the hint than over a number.
        let fits = s.width + 4 <= best.1 - best.0
        p.place(at: CGPoint(x: fits ? b.minX + x : -9_999, y: b.minY), anchor: .topLeading, proposal: .unspecified)
    }
}

/// The word for a zone with its sign, so that it never depends on color alone.
struct ZoneWord: View {
    let text: String
    let color: Color
    let good: Bool
    init(_ text: String, _ color: Color, good: Bool) { self.text = text; self.color = color; self.good = good }
    var body: some View {
        HStack(spacing: 5) {
            TIcon(good ? "CheckOutline" : "WarningAmberOutline", 16, color)
            Text(text).nt(NT.subhead.bold(), color).lineLimit(1)
        }
    }
}

// MARK: - Labels

struct Caption: View {
    let text: String
    var color: Color = Palette.textSecondary
    var bold = false
    init(_ text: String, _ color: Color = Palette.textSecondary, bold: Bool = false) { self.text = text; self.color = color; self.bold = bold }
    var body: some View { Text(text).nt(NT.caption.bold(bold ? .semibold : .regular), color).lineLimit(1) }
}

struct Dotted: View {
    let color: Color
    let text: String
    var square = false
    init(_ color: Color, _ text: String, square: Bool = false) { self.color = color; self.text = text; self.square = square }
    var body: some View {
        HStack(spacing: 6) {
            RoundedRectangle(cornerRadius: square ? 3 : 4).fill(color).frame(width: 8, height: 8)
            Text(text).nt(.caption, Palette.textSecondary).lineLimit(1)
        }
    }
}

/// A name above a figure.
struct Labelled<Below: View>: View {
    let name: String
    let value: String
    var unit = ""
    var size: CGFloat = 20
    var color: Color = Palette.textPrimary
    var end = false
    @ViewBuilder let below: () -> Below
    init(_ name: String, _ value: String, _ unit: String = "", size: CGFloat = 20, color: Color = Palette.textPrimary, end: Bool = false, @ViewBuilder below: @escaping () -> Below) {
        self.name = name; self.value = value; self.unit = unit; self.size = size; self.color = color; self.end = end; self.below = below
    }
    var body: some View {
        VStack(alignment: end ? .trailing : .leading, spacing: 0) {
            Text(name).nt(.caption, Palette.textSecondary).lineLimit(1)
            ValueUnit(value, unit, size, color)
            below()
        }
    }
}

extension Labelled where Below == EmptyView {
    init(_ name: String, _ value: String, _ unit: String = "", size: CGFloat = 20, color: Color = Palette.textPrimary, end: Bool = false) {
        self.init(name, value, unit, size: size, color: color, end: end) { EmptyView() }
    }
}

struct Fact { let name: String; let value: String; var unit = ""; var color: Color? }

/// Three equal cards, one figure each.
struct ThreeFacts: View {
    let facts: [Fact]
    init(_ facts: [Fact]) { self.facts = facts }
    var body: some View {
        HStack(spacing: TM.gap) {
            ForEach(Array(facts.enumerated()), id: \.offset) { _, f in
                TCard(padding: 14) { Labelled(f.name, f.value, f.unit, color: f.color ?? Palette.textPrimary) }
            }
        }
    }
}

/// What a page shows while the strap has nothing for it: the reason, in one line.
struct PageEmpty: View {
    let icon: String
    let tint: Color
    let loading: Bool
    let text: String
    init(_ icon: String, _ tint: Color, loading: Bool, _ text: String) { self.icon = icon; self.tint = tint; self.loading = loading; self.text = text }
    var body: some View {
        TCard {
            HStack(spacing: 14) {
                TileIcon(icon, tint, 40)
                Text(loading ? T("tuup_tr_loading") : text).nt(.body).fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}

/// A small dot, a sentence, and a figure.
struct DotLine: View {
    let color: Color
    let text: String
    var body: some View {
        HStack(spacing: 9) {
            Circle().fill(color).frame(width: 9, height: 9)
            Text(text).nt(.subhead).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
        }
    }
}

// MARK: - Drawing helpers

/// Text on a canvas; `anchor` 0 starts at x, 0.5 is centred on it, 1 ends there. `y` is the vertical middle.
func label(_ ctx: GraphicsContext, _ size: CGSize, _ text: String, _ style: NT, _ color: Color, _ x: CGFloat, _ y: CGFloat, _ anchor: CGFloat = 0.5) {
    let r = ctx.resolve(Text(text).nt(style, color))
    let s = r.measure(in: CGSize(width: 1_000, height: 200))
    let left = min(max(0, x - s.width * anchor), max(0, size.width - s.width))
    ctx.draw(r, in: CGRect(x: left, y: y - s.height / 2, width: s.width, height: s.height))
}

func hexagon(_ cx: CGFloat, _ cy: CGFloat, _ r: CGFloat) -> Path {
    Path { p in
        for i in 0...5 {
            let a = (60 * CGFloat(i) - 90) * .pi / 180
            let o = CGPoint(x: cx + r * cos(a), y: cy + r * sin(a))
            if i == 0 { p.move(to: o) } else { p.addLine(to: o) }
        }
        p.closeSubpath()
    }
}

/// `line` closed down to `y`, for the pale fill under it.
func under(_ line: Path, _ points: [CGPoint], _ y: CGFloat) -> Path {
    var p = line
    guard let a = points.first, let b = points.last else { return p }
    p.addLine(to: CGPoint(x: b.x, y: y))
    p.addLine(to: CGPoint(x: a.x, y: y))
    p.closeSubpath()
    return p
}

func straight(_ a: CGPoint, _ b: CGPoint) -> Path { Path { $0.move(to: a); $0.addLine(to: b) } }

/// Upright bars of equal width filling the row; nil is an empty slot.
struct SlimBars: View {
    let values: [Double?]
    let color: (Int) -> Color
    let height: CGFloat
    var gap: CGFloat = 3
    var radius: CGFloat = 2
    var body: some View {
        Reveal(ms: 800) { t in
            Canvas { ctx, size in
                guard !values.isEmpty else { return }
                let w = (size.width - gap * CGFloat(values.count - 1)) / CGFloat(values.count)
                for (i, v) in values.enumerated() {
                    let h = max(3, size.height * CGFloat(min(1, max(0, v ?? 0))) * t)
                    ctx.fill(capsule(CGFloat(i) * (w + gap), size.height - h, w, h, radius), with: .color(v == nil ? Palette.surfaceInset : color(i)))
                }
            }
        }.frame(height: height).accessibilityHidden(true)
    }
}
