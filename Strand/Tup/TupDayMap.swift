import StrandAnalytics
import StrandDesign
import SwiftUI

// Recovery on every day of the last months, as a map of squares. Twin of the Android file DayMap.kt.

enum DayMapMath {
    /// Four and a half months fit across a phone with squares a finger can still find.
    static let weeks = 19

    /// The Monday the map starts on: the first week with data until the map is full, then it slides along.
    static func start(first: String?, today: String) -> String {
        func monday(_ d: String) -> String { DayKey.shift(d, 1 - DayKey.weekday(d)) }
        let full = DayKey.shift(monday(today), -7 * (weeks - 1))
        return max(full, monday(first.flatMap { $0 <= today ? $0 : nil } ?? today))
    }

    /// Month names over the column where each one starts, leaving out one with no room before the next.
    static func months(_ start: String) -> [(week: Int, month: String)] {
        let byWeek = (0..<weeks).map { DayKey.month(DayKey.shift(start, $0 * 7 + 6)) }
        return byWeek.indices.filter { i in (i == 0 || byWeek[i] != byWeek[i - 1]) && i + 1 < weeks && byWeek[i + 1] == byWeek[i] }.map { ($0, byWeek[$0]) }
    }

    static func days(_ from: String, _ to: String) -> Int { (DayKey.epochDay(to) ?? 0) - (DayKey.epochDay(from) ?? 0) }
}

/// How strong the colour of a Recovery score is, 0 to 1. Green grows towards 100. Amber and red grow the other
/// way, towards the low end, so a bad day stands out and the two colours meet at their softest.
func toneStrength(_ score: Double) -> Double {
    min(1, max(0, score >= 67 ? (score - 67) / 33 : score >= 34 ? 1 - (score - 34) / 32 : 1 - score / 33))
}

/// The Recovery colour with its tone, mixed into the card so it works on any theme.
func recoveryTone(_ score: Double) -> Color {
    let soft = score >= 67 ? 0.36 : score >= 34 ? 0.55 : 0.42
    return Palette.surfaceRaised.mixed(with: Palette.recoveryColor(score), soft + (1 - soft) * toneStrength(score))
}

extension Color {
    /// This colour with `t` of `other` in it, on whichever theme is showing.
    func mixed(with other: Color, _ t: Double) -> Color {
        let (a, b) = (UIColor(self), UIColor(other))
        return Color(uiColor: UIColor { traits in
            var x: (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0)
            var y = x
            a.resolvedColor(with: traits).getRed(&x.0, green: &x.1, blue: &x.2, alpha: &x.3)
            b.resolvedColor(with: traits).getRed(&y.0, green: &y.1, blue: &y.2, alpha: &y.3)
            let k = CGFloat(t)
            return UIColor(red: x.0 + (y.0 - x.0) * k, green: x.1 + (y.1 - x.1) * k, blue: x.2 + (y.2 - x.2) * k, alpha: x.3 + (y.3 - x.3) * k)
        })
    }

    /// Black or white, whichever reads better on this colour.
    var ink: Color {
        let c = UIColor(self)
        return Color(uiColor: UIColor { traits in
            var (r, g, b, a): (CGFloat, CGFloat, CGFloat, CGFloat) = (0, 0, 0, 0)
            c.resolvedColor(with: traits).getRed(&r, green: &g, blue: &b, alpha: &a)
            let l = 0.2126 * pow(max(0, r), 2.2) + 0.7152 * pow(max(0, g), 2.2) + 0.0722 * pow(max(0, b), 2.2)
            return (l + 0.05) / 0.05 > 1.05 / (l + 0.05) ? .black : .white
        })
    }
}

/// `color` is nil for a day with nothing recorded.
struct DayMap: View {
    let start: String
    let today: String
    let selected: String
    let title: String
    let value: String
    let color: (String) -> Color?
    let onSelect: (String) -> Void
    /// Days drawn as an empty outline.
    var hollow: (String) -> Bool = { _ in false }
    @State private var width: CGFloat = 320
    @State private var sliding = false

    private let gutter: CGFloat = 14
    private let gap: CGFloat = 3

    var body: some View {
        let weeks = DayMapMath.weeks
        let pitch = max(6, (width - gutter + gap) / CGFloat(weeks))
        let total = max(0, DayMapMath.days(start, today))
        let at = min(total, max(0, DayMapMath.days(start, selected)))
        let fills = (0...total).map { color(DayKey.shift(start, $0)) }
        let outlined = (0...total).map { hollow(DayKey.shift(start, $0)) }
        func pick(_ p: CGPoint) {
            let week = min(weeks - 1, max(0, Int(p.x / pitch)))
            let day = min(6, max(0, Int(p.y / pitch)))
            onSelect(min(DayKey.shift(start, week * 7 + day), today))
        }
        return VStack(alignment: .leading, spacing: 0) {
            ZStack(alignment: .topLeading) {
                ForEach(DayMapMath.months(start), id: \.week) { m in
                    Caption(monthName(m.month, short: true)).fixedSize().offset(x: gutter + pitch * CGFloat(m.week))
                }
            }.frame(height: 18, alignment: .topLeading)
            HStack(alignment: .top, spacing: 0) {
                VStack(alignment: .leading, spacing: 0) {
                    ForEach(0..<7, id: \.self) { i in
                        Text(i % 2 == 0 ? dayLetter(dayDate(DayKey.shift(start, i))) : "").nt(NT.caption.scaled(0.88), Palette.textSecondary).lineLimit(1)
                            .frame(width: gutter, height: pitch, alignment: .leading)
                    }
                }
                Reveal(ms: 700, delay: 80) { grow in
                    Canvas { ctx, _ in
                        let side = pitch - gap
                        func corner(_ i: Int) -> CGPoint { CGPoint(x: CGFloat(i / 7) * pitch, y: CGFloat(i % 7) * pitch) }
                        for i in 0..<(weeks * 7) {
                            let fill = i <= total ? fills[i] : nil
                            let t: CGFloat = fill == nil ? 1 : min(1, max(0, grow * 1.6 - CGFloat(i / 7) / CGFloat(weeks) * 0.6))
                            let inset = side * (1 - t) / 2
                            let c = corner(i)
                            let box = Path(roundedRect: CGRect(x: c.x + inset, y: c.y + inset, width: side - inset * 2, height: side - inset * 2), cornerRadius: 3.5)
                            if i <= total, outlined[i] {
                                ctx.stroke(Path(roundedRect: CGRect(x: c.x + 0.75, y: c.y + 0.75, width: side - 1.5, height: side - 1.5), cornerRadius: 3), with: .color(Palette.textTertiary), lineWidth: 1.5)
                            } else {
                                ctx.fill(box, with: .color((fill ?? Palette.surfaceInset).opacity(i > total ? 0.45 : 1)))
                            }
                        }
                        let c = corner(at)
                        ctx.stroke(Path(roundedRect: CGRect(x: c.x - 2, y: c.y - 2, width: side + 4, height: side + 4), cornerRadius: 5), with: .color(Palette.textPrimary), lineWidth: 2)
                    }
                }
                .frame(width: pitch * CGFloat(weeks) - gap, height: pitch * 7)
                .contentShape(Rectangle())
                .onTapGesture { pick($0) }
                // Sideways only, so the page still scrolls under the finger.
                .highPriorityGesture(DragGesture(minimumDistance: 12).onChanged { v in
                    if !sliding { guard abs(v.translation.width) > abs(v.translation.height) else { return }; sliding = true }
                    pick(v.location)
                }.onEnded { _ in sliding = false })
                .accessibilityElement().accessibilityLabel(title).accessibilityValue(value)
                .accessibilityAdjustableAction { d in onSelect(DayKey.shift(start, min(total, max(0, at + (d == .increment ? 1 : -1))))) }
            }
        }
        // The width comes from the page, never from the squares, or each pass would widen the next.
        .frame(minWidth: 0, maxWidth: .infinity, alignment: .leading)
        .background(GeometryReader { g in Color.clear.onAppear { width = g.size.width }.onChange(of: g.size.width) { _, w in width = w } })
    }
}

/// The top of a map's card: what it shows, and the day picked with its number.
struct MapHeader: View {
    let icon: String
    let tint: Color
    let title: String
    let under: String
    let number: String
    let date: String
    var body: some View {
        HStack(spacing: 0) {
            TileIcon(icon, tint, 40)
            VStack(alignment: .leading, spacing: 0) {
                Text(title).nt(NT.body.bold()).lineLimit(1)
                Caption(under)
            }.frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 12)
            VStack(alignment: .trailing, spacing: 0) {
                ValueUnit(number, "", 24)
                Caption(date).fixedSize()
            }.padding(.leading, 10)
        }
    }
}

/// Red, amber and green with the tones each one goes through, and how many days fell in it.
private struct ToneLegend: View {
    let scores: [Double]
    var body: some View {
        let high = scores.filter { $0 >= 67 }.count
        let low = scores.filter { $0 < 34 }.count
        let mid = scores.count - high - low
        HStack(spacing: 4) {
            part(0, 33, low == 1 ? T("tuup_map_one_low", low) : T("tuup_tr_low_days", low))
            part(34, 66, mid == 1 ? T("tuup_map_one_mid", mid) : T("tuup_tr_mid_days", mid))
            part(67, 100, high == 1 ? T("tuup_map_one_high", high) : T("tuup_tr_high_days", high))
        }
    }
    private func part(_ from: Int, _ to: Int, _ text: String) -> some View {
        VStack(alignment: .leading, spacing: 0) {
            LinearGradient(colors: (0...4).map { recoveryTone(Double(from) + Double(to - from) * Double($0) / 4) }, startPoint: .leading, endPoint: .trailing)
                .frame(height: 7).clipShape(RoundedRectangle(cornerRadius: 4)).padding(.bottom, 6)
            Caption(T("tuup_map_range", from, to))
            Caption(text, Palette.textPrimary, bold: true)
        }.frame(maxWidth: .infinity, alignment: .leading)
    }
}

/// Recovery on every day of the last months. A button turns it into `month`, this month with its numbers.
struct RecoveryMapCard<Month: View>: View {
    let recovery: [String: Double]
    let today: String
    @ViewBuilder let month: () -> Month
    // Until a day is touched the newest score is on show, so a morning without one yet is not a dash.
    @State private var picked: String?
    @State private var numbers = false

    var body: some View {
        // Coloured and counted by the whole number on screen, so a 34 is never red.
        let known = recovery.filter { $0.key <= today }
        let start = DayMapMath.start(first: known.keys.min(), today: today)
        let shown = known.filter { $0.key >= start }.mapValues { $0.rounded() }
        let day = (picked ?? shown.keys.max()).flatMap { $0 >= start && $0 <= today ? $0 : nil } ?? today
        let score = shown[day]
        let number = score.map { "\(whole($0))" } ?? "\u{2013}"
        let date = day == today ? T("tuup_map_today") : weekdayAndDay(day)
        TCard {
            MapHeader(icon: "TupShield", tint: Palette.accent, title: T("today_metric_charge"), under: under(shown, score), number: number, date: date)
                .padding(.bottom, 12)
            if numbers { month() } else {
                DayMap(start: start, today: today, selected: day, title: T("today_metric_charge"), value: "\(date), \(number)",
                       color: { shown[$0].map(recoveryTone) }, onSelect: { picked = $0 })
                ToneLegend(scores: Array(shown.values)).padding(.top, 12)
            }
            Button { numbers.toggle() } label: {
                Text(numbers ? T("tuup_map_back") : T("tuup_map_numbers", monthName(DayKey.month(today)))).nt(NT.subhead.bold()).lineLimit(1)
                    .padding(.horizontal, 12).padding(.vertical, 10).frame(maxWidth: .infinity, minHeight: 44)
                    .background(RoundedRectangle(cornerRadius: 14).fill(Palette.surfaceInset)).contentShape(Rectangle())
            }.buttonStyle(.plain).padding(.top, 14)
        }
    }

    private func under(_ shown: [String: Double], _ score: Double?) -> String {
        if shown.isEmpty { return T("tuup_map_start") }
        if score == nil { return T("tuup_map_none") }
        if shown.count == 1 { return T("tuup_map_one_night") }
        if shown.count < 7 { return T("tuup_map_nights", shown.count) }
        return T("tuup_map_average", whole(shown.values.reduce(0, +) / Double(shown.count)), shown.count)
    }
}
