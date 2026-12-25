import StrandAnalytics
import StrandDesign
import SwiftUI

// The pages Trends opens. Each has its own picture; all of them only draw what TrendsStore worked out.
// Twin of the Android file TrendsPages.kt.

struct TrendsDetailPage: View {
    let route: TrendsRoute
    @ObservedObject private var store = TrendsStore.shared
    var body: some View {
        let data = store.data
        let today = data?.today ?? Repository.logicalDayKey(Date())
        let m = data?.minutes
        Group {
            switch route {
            case .figure(let f): FigurePage(f: f, all: data?.of(f) ?? [:], today: today, loading: data == nil)
            case .strong: StrongPage(m: m)
            case .zones: HeartZonesPage(m: m)
            case .load: LoadPage(b: data?.body)
            case .still: StillPage(m: m, today: today)
            case .energy: EnergyPage(m: m, today: today)
            case .bodyAge: BodyAgePage(m: m, today: today)
            case .nightHeart: NightHeartPage(m: m, today: today)
            case .helps: HelpsPage(data: data)
            case .records: RecordsPage(data: data, today: today)
            }
        }.modifier(TrendsLoader())
    }
}

private struct Page<Content: View>: View {
    let title: String
    let note: String
    @ViewBuilder let content: () -> Content
    init(_ title: String, _ note: String, @ViewBuilder content: @escaping () -> Content) { self.title = title; self.note = note; self.content = content }
    var body: some View { TupPage(title: title) { Note(note) } content: { content() } }
}

private let roundPen = StrokeStyle(lineWidth: 2.2, lineCap: .round, lineJoin: .round)

// MARK: - One figure over thirty days

private struct FigurePage: View {
    let f: Figure
    let all: [String: Double]
    let today: String
    let loading: Bool

    var body: some View {
        let from = DayKey.shift(today, -29)
        let points: [(i: Int, v: Double)] = (0...29).compactMap { i in all[DayKey.shift(from, i)].map { (i, $0) } }
        Page(look(f).name, T("tuup_tr_30_days")) {
            if points.count < 2 { PageEmpty(look(f).icon, look(f).tint, loading: loading, T("tuup_tr_need_days")) } else { full(points, from) }
        }
    }

    @ViewBuilder private func full(_ points: [(i: Int, v: Double)], _ from: String) -> some View {
        let usual = TrendsMath.usual(all, today: today, f)
        // Today's steps are still being counted, so they are drawn but not judged.
        let judged = f == .steps ? points.filter { $0.i != 29 } : points
        let last = points[points.count - 1]
        let unit = figureUnit(f)
        let poor: (Double) -> Bool = { v in usual.map { f.rule.higherIsBetter ? v < $0.low : v > $0.high } ?? false }
        TCard {
            HStack(alignment: .bottom, spacing: 0) {
                Labelled(last.i == 29 ? T("today_day_today") : dayAndMonth(DayKey.shift(from, last.i)), figureText(f, last.v), unit, size: 38)
                Spacer(minLength: 0)
                if let usual {
                    let word = standing(last.i, last.v, usual)
                    Labelled(T("tuup_tr_usual"), "\(figureText(f, usual.low)) \u{2013} \(figureText(f, usual.high))", end: true) {
                        if !word.text.isEmpty { Caption(word.text, word.color, bold: true) }
                    }
                }
            }.padding(.bottom, 16)
            Reveal(ms: 1300) { t in
                Pulse { pulse in Canvas { ctx, size in draw(ctx, size, t, pulse, points, usual, judged.filter { poor($0.v) }) } }
            }.frame(height: 170).accessibilityHidden(true)
            AxisLabels([0, 7, 14, 22, 29].map { dayAndMonth(DayKey.shift(from, $0)) }).padding(.top, 8).padding(.trailing, 40)
            if zip(points, points.dropFirst()).contains(where: { $1.i - $0.i > 1 }) {
                Legend(T("tuup_estimate"), Palette.metricCyan, start: 0).padding(.top, 8)
            }
        }
        if !judged.isEmpty {
            let v = judged.map(\.v)
            let u = f == .sleep || f == .steps ? "" : unit
            ThreeFacts([
                Fact(name: T("tuup_tr_average"), value: figureText(f, TrendCompare.mean(v)), unit: u),
                Fact(name: T("tuup_tr_lowest"), value: figureText(f, v.min() ?? 0), unit: u),
                Fact(name: T("tuup_tr_highest"), value: figureText(f, v.max() ?? 0), unit: u),
            ])
        }
        if usual != nil {
            TCard {
                HStack(spacing: 9) {
                    DotLine(color: Palette.statusWarning, text: T(f.rule.higherIsBetter ? "tuup_tr_days_below" : "tuup_tr_days_above"))
                    ValueUnit("\(judged.filter { poor($0.v) }.count)", T("tuup_out_of", judged.count), 18)
                }
            }
        }
        TCard { Text(say).nt(.subhead).fixedSize(horizontal: false, vertical: true) }
    }

    private var say: String {
        switch f {
        case .recovery: return T("tuup_tr_say_recovery")
        case .sleep: return T("tuup_tr_say_sleep")
        case .hrv: return T("tuup_tr_say_hrv")
        case .resting: return T("tuup_tr_say_resting")
        case .steps: return T("tuup_tr_say_steps")
        case .regularity: return T("tuup_tr_say_regularity")
        }
    }

    private func standing(_ i: Int, _ v: Double, _ usual: TrendCompare.Usual) -> (text: String, color: Color) {
        if f == .steps && i == 29 { return ("", Palette.textSecondary) }
        switch TrendCompare.standing(v, usual, higherIsBetter: f.rule.higherIsBetter) {
        case .normal: return (T("tuup_tr_in_range"), Palette.chargeColor)
        case .great: return (T("tuup_tr_better_than_range"), Palette.chargeColor)
        case .low: return (T("tuup_tr_below_range"), Palette.statusWarning)
        case .high: return (T("tuup_tr_above_range"), Palette.statusWarning)
        }
    }

    private func draw(_ ctx: GraphicsContext, _ size: CGSize, _ t: CGFloat, _ pulse: CGFloat, _ points: [(i: Int, v: Double)], _ usual: TrendCompare.Usual?, _ off: [(i: Int, v: Double)]) {
        let line = Palette.chargeColor
        let w = size.width - 44
        let values = points.map(\.v) + (usual.map { [$0.low, $0.high] } ?? [])
        let lo = values.min() ?? 0
        let hi = values.max() ?? 1
        let span = hi > lo ? hi - lo : 1
        func x(_ i: Int) -> CGFloat { 5 + (w - 10) * CGFloat(i) / 29 }
        func y(_ v: Double) -> CGFloat { 8 + (size.height - 16) * (1 - CGFloat((v - lo) / span)) }
        if let usual {
            ctx.fill(capsule(0, y(usual.high), w, max(2, y(usual.low) - y(usual.high)), 8), with: .color(line.opacity(0.18)))
            label(ctx, size, figureText(f, usual.high), .captionNumber, Palette.textSecondary, size.width, y(usual.high), 1)
            if y(usual.low) - y(usual.high) > 14 { label(ctx, size, figureText(f, usual.low), .captionNumber, Palette.textSecondary, size.width, y(usual.low), 1) }
        }
        let pts = points.map { CGPoint(x: x($0.i), y: y($0.v)) }
        ctx.drawLayer { l in
            l.clip(to: Path(CGRect(x: 0, y: 0, width: w * t + 1, height: size.height)))
            var from = 0
            for i in 1...pts.count where i == pts.count || points[i].i - points[i - 1].i > 1 {
                if i < pts.count { drawEstimate(&l, pts[i - 1], pts[i], 2, bottom: size.height) }
                let part = Array(pts[from..<i])
                if part.count == 1 { l.fill(dot(part[0], 2), with: .color(line)) } else { l.stroke(smoothPath(part), with: .color(line), style: roundPen) }
                from = i
            }
        }
        guard t > 0.97, let last = pts.last else { return }
        for p in off { ctx.fill(dot(CGPoint(x: x(p.i), y: y(p.v)), 4), with: .color(Palette.statusWarning)) }
        ctx.fill(dot(last, 5 * (1 + 1.2 * pulse)), with: .color(Palette.textPrimary.opacity(0.35 * (1 - pulse))))
        ctx.fill(dot(last, 5), with: .color(Palette.textPrimary))
    }
}

// MARK: - Heart zones

private struct HeartZonesPage: View {
    let m: TrendsMinutes?
    private static let uses = ["tuup_le_z1_for", "tuup_le_z2_for", "tuup_le_z3_for", "tuup_le_z4_for", "tuup_le_z5_for"]
    private static let feels = ["tuup_le_z1_feel", "tuup_le_z2_feel", "tuup_le_z3_feel", "tuup_le_z4_feel", "tuup_le_z5_feel"]

    /// Minutes that count as effort: zones 2 to 5.
    private func effort(_ z: [Int]?) -> Int? { z.map { $0.dropFirst().reduce(0, +) } }

    var body: some View {
        Page(T("tuup_tr_zones"), T("tuup_tr_7_days")) {
            if let m, let sum = m.zoneSum(7) { full(m, sum) } else { PageEmpty("Favorite", Palette.metricRose, loading: m == nil, T("tuup_tr_need_heart")) }
        }
    }

    @ViewBuilder private func full(_ m: TrendsMinutes, _ sum: [Int]) -> some View {
        TCard { ZoneRows(minutes: sum, before: m.zonesBefore, zones: m.zoneSet) }
        TCard {
            CardHead(T("tuup_tr_per_day")) { Note(T("tuup_tr_zones_2_up")) }.padding(.bottom, 12)
            let days = Array(m.zones.suffix(7))
            let top = CGFloat(max(30, days.compactMap { effort($0.value) }.max() ?? 0))
            Reveal(ms: 800) { t in
                HStack(spacing: 0) {
                    ForEach(Array(days.enumerated()), id: \.offset) { i, d in column(d.day, d.value, now: i == days.count - 1, top, t) }
                }
            }
        }
        TCard {
            CardHead(T("tuup_tr_last_weeks")) { Note(T("tuup_tr_zones_2_up")) }.padding(.bottom, 6)
            let weeks = (0...3).map { m.zoneSum(7, back: 7 * $0) }
            let top = CGFloat(max(1, weeks.compactMap(effort).max() ?? 0))
            ForEach(0..<4, id: \.self) { i in
                HStack(spacing: 0) {
                    Text(i == 0 ? T("tuup_tr_this_week") : i == 1 ? T("tuup_tr_last_week") : T("tuup_tr_weeks_ago", i)).nt(.subhead, i == 0 ? Palette.textPrimary : Palette.textSecondary)
                        .lineLimit(1).minimumScaleFactor(0.8).frame(width: 104, alignment: .leading)
                    stack(weeks[i], top)
                    Text(effort(weeks[i]).map { spanShort($0) } ?? "\u{2013}").nt(.bodyNumber).lineLimit(1).minimumScaleFactor(0.8).frame(width: 66, alignment: .trailing)
                }.frame(height: 38)
            }
        }
        TCard {
            CardHead(T("tuup_tr_zones_for")).padding(.bottom, 4)
            ForEach(Array((1...5).reversed()), id: \.self) { z in
                if z < 5 { RowLine() }
                HStack(spacing: 12) {
                    ZoneBadge(zone: z, size: 24)
                    VStack(alignment: .leading, spacing: 0) {
                        Text(T(Self.uses[z - 1])).nt(NT.subhead.bold()).fixedSize(horizontal: false, vertical: true)
                        Text(T(Self.feels[z - 1])).nt(.caption, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
                    }.frame(maxWidth: .infinity, alignment: .leading)
                }.padding(.vertical, 6).frame(minHeight: 52)
            }
        }
    }

    private func column(_ day: String, _ z: [Int]?, now: Bool, _ top: CGFloat, _ t: CGFloat) -> some View {
        let total = effort(z)
        return VStack(spacing: 7) {
            Caption(total.map(String.init) ?? "\u{2013}", now ? Palette.textPrimary : Palette.textSecondary, bold: true)
            VStack(spacing: 2) {
                if let z, (total ?? 0) > 0 {
                    ForEach(Array((1...4).reversed()), id: \.self) { i in
                        if z[i] > 0 { RoundedRectangle(cornerRadius: 4).fill(Palette.hrZoneColor(i + 1)).frame(width: 26, height: max(3, 92 * CGFloat(z[i]) / top * t)) }
                    }
                } else { RoundedRectangle(cornerRadius: 2).fill(Palette.surfaceInset).frame(width: 26, height: 4) }
            }.frame(height: 100, alignment: .bottom)
            Caption(dayLetter(dayDate(day)), now ? Palette.textPrimary : Palette.textSecondary, bold: now)
        }.frame(maxWidth: .infinity)
    }

    /// A week as one bar, a colour for each zone, on the scale of the fullest week.
    private func stack(_ z: [Int]?, _ top: CGFloat) -> some View {
        GeometryReader { g in
            HStack(spacing: 2) {
                if let z {
                    ForEach(1...4, id: \.self) { i in
                        if z[i] > 0 { RoundedRectangle(cornerRadius: 4).fill(Palette.hrZoneColor(i + 1)).frame(width: max(2, (g.size.width - 8) * CGFloat(z[i]) / top)) }
                    }
                }
            }.frame(height: 10)
        }.frame(height: 10).accessibilityHidden(true)
    }
}

// MARK: - Training load

private struct LoadPage: View {
    let b: BodyNumbers?
    @AppStorage(UnitPrefs.effortScaleKey) private var scaleRaw = EffortScale.whoop.rawValue

    private func text(_ v: Double) -> String { UnitFormatter.effortDisplay(v, scale: UnitPrefs.resolveEffortScale(scaleRaw)) }

    var body: some View {
        Page(T("tuup_tr_load"), T("tuup_tr_7_days")) {
            if let b, let l = b.load { full(b, l) } else { PageEmpty("TupBolt", Palette.effortColor, loading: b == nil, T("tuup_tr_load_wait")) }
        }
    }

    @ViewBuilder private func full(_ b: BodyNumbers, _ l: DayMetrics.Load) -> some View {
        let week = b.effort.suffix(7)
        TCard {
            HStack(alignment: .bottom) {
                Labelled(T("tuup_tr_load_vs"), "\(l.pct)%", size: 44)
                Spacer(minLength: 8)
                Text(loadWord(l)).nt(.headline, loadTint(l))
            }
            LoadBar(load: l).padding(.top, 16).padding(.bottom, 8)
            Caption(T("tuup_tr_load_range", DayMetrics.Load.easing, DayMetrics.Load.heavy))
        }
        ThreeFacts([
            Fact(name: T("tuup_tr_7_days"), value: text(l.week)), Fact(name: T("tuup_tr_28_days"), value: text(l.month)),
            Fact(name: T("tuup_tr_highest"), value: text(week.compactMap(\.value).max() ?? 0)),
        ])
        TCard {
            CardHead(T("tuup_tr_load_days")).padding(.bottom, 14)
            WeekColumns(bars: week.map { WeekBar(label: dayLetter(dayDate($0.day)), value: $0.value, text: $0.value.map(text), color: Palette.effortColor, today: false) })
        }
        TCard { Text(T("tuup_tr_load_say")).nt(.subhead).fixedSize(horizontal: false, vertical: true) }
    }
}

// MARK: - Strong minutes

private struct StrongPage: View {
    let m: TrendsMinutes?
    private let orange = Palette.effortColor
    private let amber = Palette.statusWarning

    var body: some View {
        let days = Array((m?.strong ?? []).suffix(7))
        let known = days.compactMap(\.value)
        Page(T("tuup_tr_strong"), T("tuup_tr_7_days")) {
            if known.isEmpty { PageEmpty("TupFlame", orange, loading: m == nil, T("tuup_tr_need_heart")) } else { full(days, known) }
        }
    }

    @ViewBuilder private func full(_ days: [(day: String, value: DayMetrics.Strong?)], _ known: [DayMetrics.Strong]) -> some View {
        let moderate = known.reduce(0) { $0 + $1.moderate }
        let vigorous = known.reduce(0) { $0 + $1.vigorous }
        let points = moderate + 2 * vigorous
        let goal = DayMetrics.weeklyGoal
        ArcGauge(Double(points) / Double(goal), orange, stroke: 17, ticks: true) {
            VStack(spacing: 0) {
                CountUp(Double(points), .number(50))
                Note(T("tuup_tr_of_minutes", goal))
                Text(points >= goal ? T("tuup_target_met") : T("tuup_tr_missing", goal - points)).nt(NT.subhead.bold(), orange)
            }
        }.frame(width: 252, height: 252).frame(maxWidth: .infinity).frame(height: 224, alignment: .top)
        let all = Double(max(1, points))
        HStack(spacing: TM.gap) {
            part(T("tuup_tr_moderate"), [(2, Palette.zone2), (3, Palette.zone3)], moderate, "= \(moderate)", Double(moderate) / all, amber)
            part(T("tuup_tr_intense"), [(4, Palette.zone4), (5, Palette.zone5)], vigorous, "\u{d7}2 = \(vigorous * 2)", Double(vigorous * 2) / all, orange)
        }
        TCard {
            CardHead(T("tuup_tr_per_day")) { HStack(spacing: 10) { Dotted(amber, T("tuup_tr_moderate")); Dotted(orange, T("tuup_tr_intense") + " \u{d7}2") } }.padding(.bottom, 12)
            let top = CGFloat(max(30, known.map(\.points).max() ?? 0))
            Reveal(ms: 800) { t in
                HStack(spacing: 0) {
                    ForEach(Array(days.enumerated()), id: \.offset) { i, d in column(d.day, d.value, now: i == days.count - 1, top, t) }
                }
            }
        }
        TCard {
            CardHead(T("tuup_tr_last_weeks")) { Note(T("tuup_tr_goal", goal)) }.padding(.bottom, 6)
            let weeks = (0...3).map { (m?.strongWeek($0) ?? []).compactMap { $0 } }
            let sums = weeks.map { $0.reduce(0) { $0 + $1.points } }
            let top = max(Double(goal) * 1.2, Double(sums.max() ?? 0))
            ForEach(0..<4, id: \.self) { i in
                HStack(spacing: 0) {
                    Text(i == 0 ? T("tuup_tr_this_week") : i == 1 ? T("tuup_tr_last_week") : T("tuup_tr_weeks_ago", i)).nt(.subhead, i == 0 ? Palette.textPrimary : Palette.textSecondary)
                        .lineLimit(1).minimumScaleFactor(0.8).frame(width: 104, alignment: .leading)
                    FillBar(Double(sums[i]) / top, i == 0 ? orange : orange.opacity(0.5), height: 8).frame(height: 16)
                        .overlay { GeometryReader { g in RoundedRectangle(cornerRadius: 1).fill(Palette.textPrimary).frame(width: 2, height: 16).offset(x: g.size.width * Double(goal) / top - 1) } }
                    Text(weeks[i].isEmpty ? "\u{2013}" : "\(sums[i])").nt(.bodyNumber).frame(width: 44, alignment: .trailing)
                    Group { if sums[i] >= goal { TIcon("CheckOutline", 18, Palette.chargeColor) } else { Color.clear.frame(height: 1) } }.frame(width: 26, alignment: .trailing)
                }.frame(height: 38)
            }
        }
    }

    private func column(_ day: String, _ s: DayMetrics.Strong?, now: Bool, _ top: CGFloat, _ t: CGFloat) -> some View {
        let ink = now ? Palette.textPrimary : Palette.textSecondary
        let a = 84 * CGFloat(s?.vigorous ?? 0) * 2 / top * t
        let b = 84 * CGFloat(s?.moderate ?? 0) / top * t
        return VStack(spacing: 7) {
            Caption(s.map { "\($0.points)" } ?? "\u{2013}", ink, bold: true)
            VStack(spacing: 2) {
                if (s?.points ?? 0) == 0 { RoundedRectangle(cornerRadius: 2).fill(Palette.surfaceInset).frame(width: 26, height: 4) } else {
                    if (s?.vigorous ?? 0) > 0 { RoundedRectangle(cornerRadius: 5).fill(orange).frame(width: 26, height: max(3, a)) }
                    if (s?.moderate ?? 0) > 0 { RoundedRectangle(cornerRadius: 5).fill(amber).frame(width: 26, height: max(3, b)) }
                }
            }.frame(height: 88, alignment: .bottom)
            Caption(dayLetter(dayDate(day)), ink, bold: now)
        }.frame(maxWidth: .infinity)
    }

    private func part(_ name: String, _ zones: [(Int, Color)], _ minutes: Int, _ counts: String, _ share: Double, _ tint: Color) -> some View {
        TCard {
            HStack(spacing: 3) {
                Text(name).nt(NT.subhead.bold()).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                ForEach(zones, id: \.0) { z in
                    Text("\(z.0)").nt(NT.captionNumber.bold(.bold), Color(hex: "#0B0C0F")).frame(width: 18, height: 18).background(RoundedRectangle(cornerRadius: 5).fill(z.1))
                }
            }
            HStack(spacing: 0) {
                ValueUnit("\(minutes)", "min", 24)
                Spacer(minLength: 0)
                Caption(counts, tint, bold: true)
            }.padding(.top, 8).padding(.bottom, 10)
            FillBar(share, tint)
        }
    }
}

// MARK: - Time sitting still

private struct StillPage: View {
    let m: TrendsMinutes?
    let today: String
    private let amber = Palette.statusWarning
    private let green = Palette.chargeColor

    var body: some View {
        Page(T("tuup_tr_still_title"), dayAndMonth(today)) {
            if let s = m?.still { day(s) } else { PageEmpty("TupSeat", amber, loading: m == nil, T("tuup_tr_need_motion")) }
            let week = m?.stillWeek ?? []
            // Today is still running, so it would only pull the average down.
            let whole = week.filter { $0.day != today }.compactMap { $0.value.map(Double.init) }
            if week.contains(where: { $0.value != nil }) {
                TCard {
                    CardHead(T("tuup_week")) { if !whole.isEmpty { Note(T("tuup_average_value", spanText(TrendCompare.mean(whole)))) } }.padding(.bottom, 14)
                    WeekColumns(bars: week.map { d in
                        WeekBar(label: dayLetter(dayDate(d.day)), value: d.value.map(Double.init), text: d.value.map { spanText(Double($0)) }, color: amber, today: d.day == today)
                    })
                }
            }
        }
    }

    private func span(_ min: Int) -> String { spanText(Double(min)) }
    private func clock(_ p: DayMetrics.Period) -> String { "\(clockOf(p.start)) \u{2013} \(clockOf(p.end))" }

    @ViewBuilder private func day(_ s: DayMetrics.Still) -> some View {
        let parts: [(name: String, value: Int, color: Color)] = [
            (T("tuup_tr_still"), s.still, amber), (T("tuup_tr_light"), s.light, green.opacity(0.45)), (T("tuup_tr_active"), s.active, green),
        ]
        TCard {
            HStack(alignment: .bottom, spacing: 0) {
                Labelled(T("tuup_tr_still_today"), span(s.still), size: 38)
                Spacer(minLength: 0)
                if let p = s.longest { Labelled(T("tuup_tr_longest"), span(p.minutes), size: 22, color: amber, end: true) { Caption(clock(p)) } }
            }.padding(.bottom, 16)
            Reveal(ms: 900) { t in
                WRow(spacing: 3) {
                    ForEach(Array(parts.filter { $0.value > 0 }.enumerated()), id: \.offset) { _, p in
                        RoundedRectangle(cornerRadius: 5).fill(p.color).frame(height: 14).weight(CGFloat(p.value))
                    }
                }.scaleEffect(x: max(0.001, t), anchor: .leading)
            }.frame(height: 14).padding(.bottom, 14)
            HStack(spacing: 0) {
                ForEach(Array(parts.enumerated()), id: \.offset) { _, p in
                    VStack(alignment: .leading, spacing: 0) { Dotted(p.color, p.name, square: true); ValueUnit(span(p.value), "", 17) }.frame(maxWidth: .infinity, alignment: .leading)
                }
            }
        }
        TCard {
            let hours = s.movingByHour
            CardHead(T("tuup_tr_move_per_hour")) { Caption(T("tuup_tr_hours_of", s.movingHours, s.knownHours), green, bold: true) }.padding(.bottom, 14)
            SlimBars(values: hours.map { $0.map { Double($0) / 60 } }, color: { (hours[$0] ?? 0) >= DayMetrics.movingHourMinutes ? green : amber }, height: 84, gap: 5, radius: 5)
            HStack(spacing: 0) {
                ForEach(hours.indices, id: \.self) { i in
                    Text(i % 3 == 0 ? "\(s.firstHour + i)h" : "").nt(NT.caption.scaled(0.92), Palette.textSecondary).fixedSize().frame(maxWidth: .infinity)
                }
            }.padding(.top, 8)
        }
        if !s.periods.isEmpty {
            let top = Array(s.periods.sorted { $0.minutes > $1.minutes }.prefix(4))
            TCard {
                CardHead(T("tuup_tr_longest_plural")) { Note(T("tuup_tr_n_today", s.periods.count)) }.padding(.bottom, 4)
                ForEach(Array(top.enumerated()), id: \.offset) { i, p in
                    if i > 0 { RowLine() }
                    HStack(spacing: 0) {
                        Text(clock(p)).nt(.subhead).monospacedDigit().lineLimit(1).frame(width: 112, alignment: .leading)
                        FillBar(Double(p.minutes) / Double(max(1, top[0].minutes)), i == 0 ? amber : amber.opacity(0.55), height: 8)
                        Text(span(p.minutes)).nt(.bodyNumber).frame(width: 60, alignment: .trailing)
                    }.frame(height: 46)
                }
            }
        }
    }
}

// MARK: - Energy

private struct EnergyPage: View {
    let m: TrendsMinutes?
    let today: String

    var body: some View {
        Page(T("tuup_tr_energy_title"), dayAndMonth(today)) {
            if let m, let e = m.energyToday { full(m, e) } else { PageEmpty("TupBattery", energyCyan, loading: m == nil, T("tuup_tr_need_night")) }
        }
    }

    @ViewBuilder private func full(_ m: TrendsMinutes, _ e: DayEnergy.Day) -> some View {
        HStack(spacing: 28) {
            EnergyBattery(level: whole(e.now))
            VStack(alignment: .leading, spacing: 0) {
                CountUp(e.now, .number(56))
                Text(T("tuup_tr_of_100_now")).nt(NT.subhead.bold(), energyCyan).padding(.bottom, 14)
                HStack(spacing: 0) {
                    if let v = e.wake { Labelled(T("tuup_tr_on_waking"), "\(whole(v))").frame(maxWidth: .infinity, alignment: .leading) }
                    if let v = e.late { Labelled(T("tuup_tr_at_23"), "\u{2248}\(whole(v))").frame(maxWidth: .infinity, alignment: .leading) }
                }
            }.frame(maxWidth: .infinity, alignment: .leading)
        }.padding(.horizontal, 10).padding(.vertical, 6)
        TCard {
            CardHead(T("tuup_tr_through_day")) { Note(clockOf(e.curve.last?.ts ?? 0)) }.padding(.bottom, 14)
            Reveal(ms: 1300) { t in Pulse { pulse in Canvas { ctx, size in line(ctx, size, t, pulse, e) } } }.frame(height: 118).accessibilityHidden(true)
            DayHours().padding(.top, 8)
        }
        TCard {
            CardHead(T("tuup_tr_in_out")) { HStack(spacing: 10) { Dotted(Palette.chargeColor, T("tuup_tr_filled")); Dotted(Palette.effortColor, T("tuup_tr_spent")) } }.padding(.bottom, 10)
            Waterfall(steps: DayEnergy.whole(e.flow))
        }
        TCard {
            CardHead(T("tuup_week")) { Note(T("tuup_tr_high_low")) }.padding(.bottom, 12)
            Reveal(ms: 900) { t in
                HStack(spacing: 0) { ForEach(Array(m.energy.enumerated()), id: \.offset) { _, d in column(d.day, d.value, t) } }
            }
        }
        Text(T("tuup_tr_energy_note")).nt(.caption, Palette.textSecondary).fixedSize(horizontal: false, vertical: true).padding(.horizontal, 4)
    }

    private func column(_ day: String, _ d: DayEnergy.Day?, _ t: CGFloat) -> some View {
        let on = day == today
        let ink = on ? Palette.textPrimary : Palette.textSecondary
        return VStack(spacing: 0) {
            Caption(d.map { "\(whole($0.high))" } ?? "\u{2013}", ink, bold: true).padding(.bottom, 4)
            RoundedRectangle(cornerRadius: 7).fill(Palette.surfaceInset).frame(width: 14, height: 92).overlay(alignment: .bottom) {
                if let d {
                    RoundedRectangle(cornerRadius: 7).fill(on ? energyCyan : energyDeep).frame(width: 14, height: max(6, 92 * CGFloat((d.high - d.low) / 100) * t))
                        .offset(y: -92 * CGFloat(d.low / 100))
                }
            }.clipShape(RoundedRectangle(cornerRadius: 7)).padding(.bottom, 4)
            Caption(d.map { "\(whole($0.low))" } ?? "\u{2013}", ink, bold: true)
            Caption(dayLetter(dayDate(day)), ink, bold: on)
        }.frame(maxWidth: .infinity)
    }

    private func line(_ ctx: GraphicsContext, _ size: CGSize, _ t: CGFloat, _ pulse: CGFloat, _ e: DayEnergy.Day) {
        let start = dayStartSec(today)
        let top: CGFloat = 20
        let bottom = size.height - 2
        func x(_ s: Int) -> CGFloat { size.width * min(1, max(0, CGFloat(s - start) / 86_400)) }
        func y(_ v: Double) -> CGFloat { bottom - (bottom - top) * CGFloat(v / 100) }
        for v in [0.0, 50, 100] { ctx.stroke(straight(CGPoint(x: 0, y: y(v)), CGPoint(x: size.width, y: y(v))), with: .color(Palette.hairline), lineWidth: 1) }
        let pts = e.curve.map { CGPoint(x: x($0.ts), y: y($0.v)) }
        guard let last = pts.last else { return }
        let line = smoothPath(pts)
        ctx.drawLayer { l in
            l.clip(to: Path(CGRect(x: 0, y: 0, width: size.width * t + 1, height: size.height)))
            l.fill(under(line, pts, bottom), with: .color(energyCyan.opacity(0.18)))
            l.stroke(line, with: .color(energyCyan), style: StrokeStyle(lineWidth: 2.4, lineCap: .round, lineJoin: .round))
        }
        guard t > 0.97 else { return }
        let style = NT.captionNumber.bold()
        if let late = e.late {
            let end = CGPoint(x: x(start + 23 * 3_600), y: y(late))
            ctx.stroke(straight(last, end), with: .color(energyCyan), style: StrokeStyle(lineWidth: 2, lineCap: .round, dash: [2, 5]))
            if end.x - last.x > 30 { label(ctx, size, "\(whole(late))", style, Palette.textSecondary, end.x, end.y - 11) }
        }
        if let peak = e.curve.max(by: { $0.v < $1.v }) { label(ctx, size, "\(whole(e.high))", style, Palette.textPrimary, x(peak.ts), y(peak.v) - 10) }
        ctx.fill(dot(last, 4 * (1 + 1.4 * pulse)), with: .color(Palette.textPrimary.opacity(0.35 * (1 - pulse))))
        ctx.fill(dot(last, 4), with: .color(Palette.textPrimary))
    }
}

/// A battery half full of moving water.
struct EnergyBattery: View {
    let level: Int
    var height: CGFloat = 204
    var body: some View {
        Reveal(ms: 1500, delay: 150) { t in
            Pulse(ms: 4_200) { phase in
                Canvas { ctx, size in
                    let k = size.height / 204
                    ctx.fill(capsule(size.width / 3, 0, size.width / 3, 10 * k, 4 * k), with: .color(Palette.hairlineStrong))
                    let body = CGRect(x: 2 * k, y: 15 * k, width: size.width - 4 * k, height: size.height - 17 * k)
                    let inside = Path(roundedRect: body.insetBy(dx: 2 * k, dy: 2 * k), cornerRadius: 26 * k)
                    let surface = body.maxY - body.height * CGFloat(level) / 100 * t
                    func sea(_ shift: CGFloat, _ dy: CGFloat) -> Path {
                        Path { p in
                            p.move(to: CGPoint(x: 0, y: body.maxY))
                            for x in stride(from: CGFloat(0), through: size.width + 2, by: 2) {
                                p.addLine(to: CGPoint(x: x, y: surface + dy + sin((x / size.width * 1.3 + shift) * 2 * .pi) * 5 * k))
                            }
                            p.addLine(to: CGPoint(x: size.width, y: body.maxY))
                            p.closeSubpath()
                        }
                    }
                    ctx.drawLayer { l in
                        l.clip(to: inside)
                        l.fill(sea(-phase, 0), with: .color(energyDeep))
                        l.fill(sea(phase + 0.45, 5 * k), with: .color(energyCyan))
                    }
                    ctx.stroke(Path(roundedRect: body, cornerRadius: 28 * k), with: .color(Palette.hairlineStrong), lineWidth: 4 * k)
                }
            }
        }.frame(width: height * 128 / 204, height: height).accessibilityHidden(true)
    }
}

/// Where the energy came from and went, each step starting where the last one ended.
private struct Waterfall: View {
    let steps: [Int]
    var body: some View {
        let names = [T("tuup_tr_night"), T("nav_sleep"), T("tuup_tr_routine"), T("today_metric_effort"), T("nav_stress"), T("tuup_tr_pause"), T("tuup_now")]
        VStack(spacing: 6) {
            Reveal(ms: 1500, delay: 200) { t in Canvas { ctx, size in draw(ctx, size, t) } }.frame(height: 136)
            HStack(spacing: 0) {
                ForEach(0..<7, id: \.self) { i in
                    Text(names[i]).nt(NT.caption.scaled(0.88).bold(i == 6 ? .semibold : .regular), i == 6 ? Palette.textPrimary : Palette.textSecondary).lineLimit(1).fixedSize().frame(maxWidth: .infinity)
                }
            }
        }
    }

    private func draw(_ ctx: GraphicsContext, _ size: CGSize, _ t: CGFloat) {
        guard steps.count >= 7 else { return }
        let slot = size.width / 7
        let w: CGFloat = 28
        func y(_ v: Int) -> CGFloat { size.height - (size.height - 20) * CGFloat(v) / 100 }
        var level = steps[0]
        for i in 0...6 {
            let shown = min(1, max(0, t * 7 - CGFloat(i)))
            let total = i == 0 || i == 6
            let from = total ? 0 : level
            let to = total ? steps[i] : level + steps[i]
            let hi = max(from, to)
            let lo = min(from, to)
            let h = max(2, (y(lo) - y(hi)) * shown)
            let color = i == 6 ? energyCyan : i == 0 ? Palette.hairlineStrong : steps[i] >= 0 ? Palette.chargeColor : Palette.effortColor
            ctx.fill(capsule(slot * CGFloat(i) + (slot - w) / 2, to >= from ? y(lo) - h : y(hi), w, h, 6), with: .color(color))
            if shown > 0.9 { label(ctx, size, total || steps[i] == 0 ? "\(steps[i])" : signed(Double(steps[i])), NT.captionNumber.bold(), Palette.textPrimary, slot * (CGFloat(i) + 0.5), y(hi) - 10) }
            if !total { level = to }
        }
    }
}

// MARK: - Body age

private struct BodyAgePage: View {
    let m: TrendsMinutes?
    let today: String
    @EnvironmentObject private var profile: ProfileStore
    private let purple = Palette.sleepREM

    var body: some View {
        Page(T("tuup_tr_body_age"), monthName(DayKey.month(today))) {
            if let b = m?.bodyAge { full(b) } else { PageEmpty("TupRings", purple, loading: m == nil, T("tuup_tr_need_nights")) }
        }
    }

    private func tint(_ v: Double) -> Color? { v < 0 ? Palette.chargeColor : v > 0 ? Palette.statusWarning : nil }

    @ViewBuilder private func full(_ b: BodyAgeRead) -> some View {
        let body = whole(b.result.body)
        let real = whole(b.result.real)
        let settling = b.settling
        ZStack {
            if let settling { SettlingRing(nights: settling, size: 200) } else { TreeRings(age: body, real: real) }
            VStack(spacing: 0) {
                CountUp(Double(settling ?? body), .number(44))
                Text(settling != nil ? T("tuup_tr_of_nights", TrendsMath.bodyAgeNights) : T("tuup_tr_years")).nt(NT.subhead.bold(), purple)
            }
        }.frame(maxWidth: .infinity).frame(height: 268)
        if let n = settling { LearningCard(nights: n, need: TrendsMath.bodyAgeNights, note: T("tuup_cal_age")) }
        let gap = body - real
        let moved = b.history.count < 2 ? nil : ((b.result.body - b.history[b.history.count - 2].age) * 10).rounded() / 10
        if settling == nil { ThreeFacts([
            Fact(name: T("tuup_tr_real_age"), value: "\(real)"),
            Fact(name: T("tuup_tr_difference"), value: gap == 0 ? "0" : signed(Double(gap)), unit: T(abs(gap) == 1 ? "tuup_tr_year" : "tuup_tr_years"), color: tint(Double(gap))),
            Fact(name: T("tuup_tr_this_month"), value: moved.map { $0 == 0 ? "0" : signed($0, oneDecimal) } ?? "\u{2013}", color: moved.flatMap(tint)),
        ]) }
        if profile.age == 30 && profile.weightKg == 75 && profile.heightCm == 178 {
            TCard { DotLine(color: Palette.statusWarning, text: T("tuup_tr_check_profile")) }
        }
        TCard {
            CardHead(T("tuup_tr_what_changes")) { HStack(spacing: 10) { Dotted(Palette.chargeColor, T("tuup_tr_younger")); Dotted(Palette.statusWarning, T("tuup_tr_older")) } }.padding(.bottom, 4)
            let rows = b.result.factors.sorted { $0.years < $1.years }
            let top = max(0.5, rows.map { abs($0.years) }.max() ?? 0.5)
            ForEach(Array(rows.enumerated()), id: \.element.key) { i, f in
                if i > 0 { RowLine() }
                FactorRow(f: f, value: value(f.key, b), share: f.years / top)
            }
        }
        if settling == nil && b.history.count >= 2 {
            TCard {
                CardHead(T("tuup_tr_n_months", b.history.count)) { Note(T("tuup_tr_age_note")) }.padding(.bottom, 14)
                let word = T("tuup_tr_real_age_n", real)
                Reveal(ms: 1300) { t in Canvas { ctx, size in months(ctx, size, t, b, word) } }.frame(height: 126).accessibilityHidden(true)
                HStack(spacing: 0) {
                    ForEach(b.history, id: \.month) { h in Text(monthName(h.month, short: true)).nt(.caption, Palette.textSecondary).frame(maxWidth: .infinity) }
                }
            }
        }
    }

    private func months(_ ctx: GraphicsContext, _ size: CGSize, _ t: CGFloat, _ b: BodyAgeRead, _ word: String) {
        let v = b.history.map(\.age)
        let age = b.result.real
        let lo = min(v.min() ?? age, age) - 0.4
        let hi = max(v.max() ?? age, age) + 0.4
        let top: CGFloat = 26
        let bottom = size.height - 14
        func y(_ q: Double) -> CGFloat { top + (bottom - top) * CGFloat((hi - q) / (hi - lo)) }
        let slot = size.width / CGFloat(v.count)
        let pts = v.enumerated().map { CGPoint(x: slot * (CGFloat($0) + 0.5), y: y($1)) }
        let line = smoothPath(pts)
        ctx.fill(under(line, pts, y(age)), with: .color(purple.opacity(0.16)))
        ctx.stroke(straight(CGPoint(x: 0, y: y(age)), CGPoint(x: size.width, y: y(age))), with: .color(Palette.textTertiary), style: StrokeStyle(lineWidth: 1.5, dash: [3, 5]))
        let above = TrendCompare.mean(v) <= age
        label(ctx, size, word, .captionNumber, Palette.textSecondary, size.width, y(age) + (above ? -10 : 10), 1)
        ctx.drawLayer { l in
            l.clip(to: Path(CGRect(x: 0, y: 0, width: size.width * t + 1, height: size.height)))
            l.stroke(line, with: .color(purple), style: StrokeStyle(lineWidth: 2.6, lineCap: .round, lineJoin: .round))
        }
        for (i, p) in pts.enumerated() {
            let last = i == pts.count - 1
            ctx.fill(dot(p, last ? 5 : 3.5), with: .color(purple))
            label(ctx, size, oneDecimal(v[i]), .captionNumber, last ? Palette.textPrimary : Palette.textSecondary, p.x, p.y + (above ? 13 : -13))
        }
    }

    private func value(_ key: String, _ b: BodyAgeRead) -> String {
        switch key {
        case "rhr": return b.inputs.restingHR.map { "\(whole($0)) bpm" } ?? ""
        case "vo2max": return b.inputs.vo2max.map { "\(whole($0))" } ?? ""
        case "sleep": return b.inputs.sleepHours.map { spanText($0 * 60) } ?? ""
        case "consistency": return b.inputs.sleepConsistency.map { "\(whole($0 * 100))%" } ?? ""
        case "hrv": return b.inputs.rmssd.map { "\(whole($0)) ms" } ?? ""
        case "steps": return b.inputs.steps.map(grouped) ?? ""
        case "zones": return b.strong.map { T("tuup_tr_min_week", whole($0)) } ?? ""
        case "strength": return b.strength.map { T("tuup_tr_min_week", whole($0)) } ?? ""
        default: return ""
        }
    }
}

private struct FactorRow: View {
    let f: BodyAge.Factor
    let value: String
    let share: Double
    private var name: String {
        switch f.key {
        case "rhr": return T("tuup_resting")
        case "vo2max": return T("tuup_tr_vo2")
        case "sleep": return T("nav_sleep")
        case "consistency": return T("tuup_tr_sleep_even")
        case "hrv": return T("tuup_hrv")
        case "steps": return T("tuup_steps")
        case "zones": return T("tuup_tr_strong")
        default: return T("tuup_tr_strength")
        }
    }
    var body: some View {
        let shown = (f.years * 10).rounded() / 10
        let color = shown < 0 ? Palette.chargeColor : shown > 0 ? Palette.statusWarning : Palette.textSecondary
        HStack(spacing: 0) {
            Text(name).nt(.subhead).lineLimit(1).frame(width: 108, alignment: .leading)
            Caption(value).frame(width: 82, alignment: .leading)
            Reveal { t in
                Canvas { ctx, size in
                    let mid = size.width / 2
                    ctx.fill(capsule(mid - 1, 0, 2, size.height, 1), with: .color(Palette.hairlineStrong))
                    let w = (mid - 4) * CGFloat(abs(share)) * t
                    if shown != 0 { ctx.fill(capsule(share < 0 ? mid - 3 - w : mid + 3, 7, w, 8, 4), with: .color(color)) }
                }
            }.frame(height: 22).accessibilityHidden(true)
            Text(shown == 0 ? "0" : signed(shown, oneDecimal)).nt(NT.bodyNumber.bold(), color).lineLimit(1).frame(width: 44, alignment: .trailing)
        }.frame(height: 42)
    }
}

/// One ring a year, like a trunk. Years the body has not "spent" (or has overspent) are dashed.
struct TreeRings: View {
    let age: Int
    let real: Int
    var diameter: CGFloat = 264
    /// Draws one ring in so many when it is small.
    var every = 1
    var body: some View {
        Reveal(ms: 1600) { grow in
            Pulse(ms: 90_000) { turn in
                Canvas { ctx, size in
                    let c = size.width / 2
                    let total = max(age, real, 1)
                    let inner: CGFloat = every == 1 ? 46 : diameter * 0.08
                    let step = (c - diameter * 0.02 - inner) / CGFloat(total) / 1.06
                    var l = ctx
                    l.translateBy(x: c, y: c)
                    l.rotate(by: .degrees(Double(turn) * 360))
                    let count = Int((CGFloat(total) * grow).rounded())
                    guard count >= 1 else { return }
                    for k in 1...count where k % every == 0 || k == age || k == total {
                        // Rings up to the smaller age are plain; between the two ages they show the difference.
                        let beyond = k > min(age, real)
                        let edge = k == age
                        let color = edge ? Palette.sleepREM : !beyond ? Palette.sleepREM.opacity(0.28 + 0.5 * Double((k * 7) % 5) / 5) : age < real ? Palette.textTertiary : Palette.statusWarning.opacity(0.8)
                        l.stroke(ring(inner + step * CGFloat(k)), with: .color(color), style: StrokeStyle(lineWidth: edge ? 2.6 : 1.1, lineJoin: .round, dash: beyond && !edge ? [2, 4] : []))
                    }
                }
            }
        }.frame(width: diameter, height: diameter).accessibilityHidden(true)
    }

    private func ring(_ r: CGFloat) -> Path {
        Path { p in
            for i in 0...48 {
                let a = 2 * CGFloat.pi * CGFloat(i) / 48
                let q = r * (1 + 0.030 * sin(2 * a + 0.6) + 0.022 * sin(3 * a + 2) + 0.010 * sin(5 * a))
                let o = CGPoint(x: q * cos(a), y: q * sin(a))
                if i == 0 { p.move(to: o) } else { p.addLine(to: o) }
            }
            p.closeSubpath()
        }
    }
}

// MARK: - The heart asleep

private struct NightHeartPage: View {
    let m: TrendsMinutes?
    let today: String
    private let rose = Palette.metricRose
    private let green = Palette.chargeColor

    var body: some View {
        Page(T("tuup_tr_asleep"), dayAndMonth(today)) {
            if let n = m?.night { night(n) } else { PageEmpty("Favorite", rose, loading: m == nil, T("tuup_tr_need_night_heart")) }
            let nights = m?.nights ?? []
            let known = nights.compactMap(\.value)
            if !known.isEmpty { week(nights, known) }
        }
    }

    private func lowWord(_ minute: Int) -> (text: String, color: Color) {
        let mid = DayMetrics.middleOfNight
        if mid.contains(minute) { return (T("tuup_tr_mid_night").lowercased(), Palette.chargeColor) }
        if minute > mid.upperBound && minute < 720 { return (T("tuup_tr_late").lowercased(), Palette.statusWarning) }
        return (T("tuup_tr_early"), Palette.chargeColor)
    }

    @ViewBuilder private func night(_ n: DayMetrics.Night) -> some View {
        let awake = whole(n.awakeBpm)
        let asleep = whole(n.asleepBpm)
        let low = Calendar.current.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: TimeInterval(n.lowSec)))
        let word = lowWord((low.hour ?? 0) * 60 + (low.minute ?? 0))
        TCard {
            HStack(alignment: .bottom, spacing: 0) {
                Labelled(T("tuup_tr_drop"), "\(whole(n.dropPct))%", size: 38)
                Spacer(minLength: 0)
                Labelled(T("tuup_tr_low_point"), clockOf(n.lowSec), size: 22, end: true) { Caption(word.text, word.color, bold: true) }
            }.padding(.bottom, 16)
            let mark = T("tuup_tr_awake_n", awake)
            Reveal(ms: 1500) { t in Pulse(ms: 1900) { pulse in Canvas { ctx, size in line(ctx, size, t, pulse, n, mark) } } }.frame(height: 158).accessibilityHidden(true)
            AxisLabels((0...4).map { clockOf(n.start + (n.end - n.start) * $0 / 4) }).padding(.top, 8)
        }
        TCard {
            let top = Double(max(awake, asleep)) * 1.1
            row("LightModeOutline", T("tuup_tr_awake"), awake, Double(awake) / top, Palette.statusWarning)
            row("BedtimeOutline", T("tuup_tr_asleep_word"), asleep, Double(asleep) / top, Palette.restColor)
        }
    }

    private func row(_ icon: String, _ name: String, _ bpm: Int, _ share: Double, _ tint: Color) -> some View {
        HStack(spacing: 0) {
            TIcon(icon, 18, tint).padding(.trailing, 10)
            Text(name).nt(.subhead).lineLimit(1).frame(width: 78, alignment: .leading)
            FillBar(share, tint, height: 8)
            ValueUnit("\(bpm)", "bpm", 16).frame(width: 70, alignment: .trailing)
        }.frame(height: 38)
    }

    private func line(_ ctx: GraphicsContext, _ size: CGSize, _ t: CGFloat, _ pulse: CGFloat, _ n: DayMetrics.Night, _ word: String) {
        let lo = n.lowBpm - 6
        let hi = max(n.curve.map(\.v).max() ?? 0, n.awakeBpm) + 1
        let top: CGFloat = 18
        func x(_ s: Int) -> CGFloat { size.width * CGFloat(s - n.start) / CGFloat(max(1, n.end - n.start)) }
        func y(_ v: Double) -> CGFloat { top + (size.height - top) * CGFloat((hi - v) / (hi - lo)) }
        ctx.stroke(straight(CGPoint(x: 0, y: y(n.awakeBpm)), CGPoint(x: size.width, y: y(n.awakeBpm))), with: .color(Palette.textTertiary), style: StrokeStyle(lineWidth: 1.5, dash: [3, 5]))
        label(ctx, size, word, .captionNumber, Palette.textSecondary, size.width, y(n.awakeBpm) - 10, 1)
        let pts = n.curve.map { CGPoint(x: x($0.ts), y: y($0.v)) }
        let line = smoothPath(pts)
        ctx.drawLayer { l in
            l.clip(to: Path(CGRect(x: 0, y: 0, width: size.width * t + 1, height: size.height)))
            l.fill(under(line, pts, size.height), with: .color(rose.opacity(0.18)))
            l.stroke(line, with: .color(rose), style: StrokeStyle(lineWidth: 1.1, lineCap: .round, lineJoin: .round))
        }
        guard t > 0.97 else { return }
        let p = CGPoint(x: x(n.lowSec), y: y(n.lowBpm))
        ctx.stroke(straight(p, CGPoint(x: p.x, y: size.height)), with: .color(green), lineWidth: 1.5)
        ctx.stroke(dot(p, 5 * (1 + 1.6 * pulse)), with: .color(green.opacity(0.7 * (1 - pulse))), lineWidth: 1.5)
        ctx.fill(dot(p, 5), with: .color(green))
        label(ctx, size, "\(whole(n.lowBpm))", NT.captionNumber.bold(), Palette.textPrimary, p.x, p.y - 16)
    }

    @ViewBuilder private func week(_ nights: [(day: String, value: NightPoint?)], _ known: [NightPoint]) -> some View {
        TCard {
            CardHead(T("tuup_tr_low_point")) { HStack(spacing: 10) { Dotted(green, T("tuup_tr_mid_night")); Dotted(Palette.statusWarning, T("tuup_tr_late")) } }.padding(.bottom, 14)
            Reveal { t in
                Canvas { ctx, size in
                    let w = size.width - 34
                    // 22h to 9h on one line: hours before midnight are negative.
                    func at(_ min: Int) -> Int { min > 720 ? min - 1_440 : min }
                    let lows = known.map { at($0.lowMinute) }
                    let lo = min(60, lows.min() ?? 60)
                    let hi = max(360, lows.max() ?? 360)
                    func y(_ m: Int) -> CGFloat { 9 + (size.height - 18) * CGFloat(m - lo) / CGFloat(hi - lo) }
                    let a = y(DayMetrics.middleOfNight.lowerBound)
                    let b = y(DayMetrics.middleOfNight.upperBound)
                    ctx.fill(capsule(0, a, w, b - a, 8), with: .color(green.opacity(0.18)))
                    label(ctx, size, "2h", .captionNumber, Palette.textSecondary, size.width, a, 1)
                    label(ctx, size, "5h", .captionNumber, Palette.textSecondary, size.width, b, 1)
                    for (i, n) in nights.enumerated() {
                        guard let p = n.value else { continue }
                        let m = at(p.lowMinute)
                        ctx.fill(dot(CGPoint(x: w * (CGFloat(i) + 0.5) / 7, y: y(m)), (n.day == today ? 7 : 5.5) * t), with: .color(m > DayMetrics.middleOfNight.upperBound ? Palette.statusWarning : green))
                    }
                }
            }.frame(height: 104).accessibilityHidden(true)
            HStack(spacing: 0) {
                ForEach(nights, id: \.day) { n in
                    Text(dayLetter(dayDate(n.day))).nt(NT.caption.bold(n.day == today ? .bold : .regular), n.day == today ? Palette.textPrimary : Palette.textSecondary).frame(maxWidth: .infinity)
                }
            }.padding(.top, 8).padding(.trailing, 34)
        }
        TCard {
            CardHead(T("tuup_tr_drop_per_night")) { Note(T("tuup_average_value", "\(whole(TrendCompare.mean(known.map(\.dropPct))))%")) }.padding(.bottom, 14)
            WeekColumns(bars: nights.map { n in
                WeekBar(label: dayLetter(dayDate(n.day)), value: n.value.map { max(0, $0.dropPct) }, text: n.value.map { "\(whole($0.dropPct))" }, color: rose, today: n.day == today)
            })
        }
    }
}

// MARK: - What helps

/// The effect of each habit on Recovery, and how far the others are from having one.
private struct HelpsPage: View {
    let data: TrendsData?
    var body: some View {
        Page(T("tuup_tr_helps"), "") {
            if let data { full(data) } else { PageEmpty("TupRise", Palette.chargeColor, loading: true, "") }
        }
    }

    @ViewBuilder private func full(_ data: TrendsData) -> some View {
        let auto = data.helpers.filter { $0.auto != nil }.map { (helper: $0, days: MorningCheck.Habit?.none) }
        let asked = data.habits.compactMap { h in h.delta.map { (helper: Helper(auto: nil, name: h.question, delta: $0), days: Optional(h)) } }
        let effects = (auto + asked).sorted { abs($0.helper.delta) > abs($1.helper.delta) }
        let most = max(10, effects.first.map { abs($0.helper.delta) } ?? 10)
        if !effects.isEmpty {
            TCard {
                CardHead(T("tuup_he_effect")) { Note(T("tuup_he_points")) }
                ForEach(Array(effects.enumerated()), id: \.offset) { i, e in
                    if i > 0 { RowLine() }
                    let points = whole(e.helper.delta)
                    let tint = points > 0 ? Palette.chargeColor : points < 0 ? Palette.statusCritical : Palette.textSecondary
                    VStack(spacing: 10) {
                        row(e.helper.auto == nil ? habitLook(e.helper.name).icon : "TupStrap", helperName(e.helper),
                            e.days.map { T("tuup_he_yes_no", $0.yes, $0.no) } ?? T("tuup_he_auto")) {
                            Text(points == 0 ? "0" : signed(e.helper.delta)).nt(.number(26), tint).lineLimit(1)
                        }
                        FillBar(abs(e.helper.delta) / most, tint)
                    }.padding(.vertical, 14)
                }
            }
        }
        let counting = data.habits.filter { $0.delta == nil }
        if !counting.isEmpty {
            TCard {
                CardHead(T("tuup_he_counting"))
                ForEach(Array(counting.enumerated()), id: \.offset) { i, h in
                    if i > 0 { RowLine() }
                    let yes = h.missingYes > 0
                    let missing = yes ? h.missingYes : h.missingNo
                    let text = yes ? (missing == 1 ? T("tuup_he_yes_one") : T("tuup_he_yes_many", missing)) : (missing == 1 ? T("tuup_he_no_one") : T("tuup_he_no_many", missing))
                    let l = habitLook(h.question)
                    row(l.icon, l.name ?? NSLocalizedString(h.question, comment: ""), text) {
                        HStack(spacing: 4) {
                            ForEach(0..<MorningCheck.daysEachSide, id: \.self) { d in
                                Capsule().fill(d < MorningCheck.daysEachSide - missing ? Palette.chargeColor : Palette.surfaceInset).frame(width: 14, height: 6)
                            }
                        }.accessibilityHidden(true)
                    }.frame(minHeight: 68)
                }
            }
            Text(T("tuup_he_rule")).nt(.subhead, Palette.textSecondary).multilineTextAlignment(.center).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity)
        }
    }

    private func row<V: View>(_ icon: String, _ name: String, _ note: String, @ViewBuilder _ trailing: () -> V) -> some View {
        HStack(spacing: 0) {
            TIcon(icon, 22, Palette.textSecondary).padding(.trailing, 12)
            VStack(alignment: .leading, spacing: 0) {
                Text(name).nt(NT.body.bold(.medium)).lineLimit(2)
                Note(note)
            }.frame(maxWidth: .infinity, alignment: .leading).padding(.trailing, 10)
            trailing()
        }
    }
}

// MARK: - Records

private struct RecordsPage: View {
    let data: TrendsData?
    let today: String
    @AppStorage(UnitPrefs.effortScaleKey) private var scaleRaw = EffortScale.whoop.rawValue
    private var scale: EffortScale { UnitPrefs.resolveEffortScale(scaleRaw) }

    var body: some View {
        Page(T("tuup_tr_records"), monthName(DayKey.month(today))) {
            if let data, !data.records.isEmpty { full(data) } else { PageEmpty("TupTrophy", medalGold, loading: data == nil, T("tuup_tr_need_days")) }
        }
    }

    @ViewBuilder private func full(_ data: TrendsData) -> some View {
        let fresh = data.records.filter(\.thisMonth).count
        ZStack(alignment: .leading) {
            TrophyPicture()
            VStack(alignment: .leading, spacing: 0) {
                CountUp(Double(fresh), .number(58), Color(hex: "#2A1A00"))
                Text(T(fresh == 1 ? "tuup_tr_record_month" : "tuup_tr_records_month")).nt(NT.subhead.bold(), Color(hex: "#4A2E00"))
            }.padding(.leading, TM.cardPadding)
        }.frame(height: 136).background(medalGold).clipShape(RoundedRectangle(cornerRadius: TM.cardRadius))
        let rows = stride(from: 0, to: data.records.count, by: 3).map { $0 }
        ForEach(rows, id: \.self) { r in
            HStack(spacing: TM.gap) {
                ForEach(0..<3, id: \.self) { i in
                    if r + i < data.records.count { Medal(r: data.records[r + i], scale: scale, index: r + i) } else { Color.clear.frame(maxWidth: .infinity) }
                }
            }.fixedSize(horizontal: false, vertical: true)
        }
        let rowsOfMonth = lines(data)
        if !rowsOfMonth.isEmpty {
            let month = DayKey.month(today)
            let last = DayKey.month(today, -1)
            TCard {
                CardHead(T("tuup_tr_month_vs", monthName(month).upperFirst, monthName(last))) {
                    HStack(spacing: 10) { Dotted(Palette.textPrimary, monthName(month, short: true)); Dotted(Palette.textTertiary, monthName(last, short: true)) }
                }
                ForEach(Array(rowsOfMonth.enumerated()), id: \.offset) { _, l in compare(l) }
            }
        }
    }

    private struct Line {
        let figure: Figure?
        let name: String
        let tint: Color
        let now: Double
        let before: Double
        let text: (Double) -> String
        let higher: Bool?
        let same: Double
    }

    private func lines(_ data: TrendsData) -> [Line] {
        func mean(_ all: [String: Double], _ month: String, _ skipToday: Bool) -> Double? {
            let v = all.filter { $0.key.hasPrefix(month) && !(skipToday && $0.key == today) }.map(\.value)
            return v.count >= TrendCompare.minPerSide ? TrendCompare.mean(v) : nil
        }
        let order: [Figure?] = [.recovery, .sleep, nil, .resting, .hrv, .steps]
        return order.compactMap { f in
            let all = f.map { data.of($0) } ?? data.effort
            let skip = f == nil || f == .steps
            guard let a = mean(all, DayKey.month(today), skip), let b = mean(all, DayKey.month(today, -1), skip) else { return nil }
            guard let f else {
                let fine = scale == .whoop
                return Line(figure: nil, name: T("today_metric_effort"), tint: Palette.effortColor, now: UnitFormatter.effortValue(a, scale: scale), before: UnitFormatter.effortValue(b, scale: scale),
                            text: { fine ? oneDecimal($0) : "\(whole($0))" }, higher: nil, same: fine ? 0.4 : 2)
            }
            return Line(figure: f, name: look(f).name, tint: f == .steps ? energyCyan : look(f).tint, now: a, before: b, text: { figureText(f, $0) }, higher: f.rule.higherIsBetter, same: f.rule.same)
        }
    }

    private func compare(_ l: Line) -> some View {
        let top = max(l.now, l.before) * 1.15
        // More effort is neither good nor bad by itself.
        let color: Color = {
            guard let higher = l.higher, abs(l.now - l.before) >= l.same else { return Palette.textSecondary }
            return (l.now > l.before) == higher ? Palette.chargeColor : Palette.statusWarning
        }()
        // The gap between the two printed figures, so the row adds up on screen.
        let gap = l.figure == nil && scale == .whoop ? Double(whole(l.now * 10) - whole(l.before * 10)) / 10 : Double(whole(l.now) - whole(l.before))
        let change = l.text(l.now) == l.text(l.before) ? "=" : l.figure == .sleep && abs(gap) < 60 ? signed(gap) + " min" : signed(gap, l.text)
        return HStack(spacing: 0) {
            Text(l.name).nt(.subhead).lineLimit(1).frame(width: 98, alignment: .leading)
            VStack(spacing: 5) { FillBar(l.now / top, l.tint, height: 8); FillBar(l.before / top, Palette.textTertiary, height: 8) }
            VStack(alignment: .trailing, spacing: 0) { Caption(l.text(l.now), Palette.textPrimary, bold: true); Caption(l.text(l.before)) }.frame(width: 58, alignment: .trailing)
            Text(change).nt(NT.captionNumber.bold(), color).lineLimit(1).minimumScaleFactor(0.8).frame(width: 54, alignment: .trailing)
        }.frame(height: 56)
    }
}

private struct Medal: View {
    let r: PersonalRecord
    let scale: EffortScale
    let index: Int
    private var words: (icon: String, name: String, value: String, unit: String) {
        let v = r.best.value
        switch r.kind {
        case .sleep: return ("BedtimeOutline", T("tuup_tr_best_sleep"), spanText(v), "")
        case .recovery: return ("TupShield", T("today_metric_charge"), "\(whole(v))", "")
        case .resting: return ("Favorite", T("tuup_resting"), "\(whole(v))", "bpm")
        case .hrv: return ("MonitorHeartOutline", T("tuup_hrv"), "\(whole(v))", "ms")
        case .steps: return ("TupSteps", T("tuup_steps"), grouped(v), "")
        case .effort: return ("TupFlame", T("today_metric_effort"), UnitFormatter.effortDisplay(v, scale: scale), "")
        }
    }
    var body: some View {
        let w = words
        let tint = r.thisMonth ? medalGold : Palette.textSecondary
        VStack(spacing: 0) {
            Reveal(ms: 600, delay: 200 + Double(index) * 90) { t in
                ZStack {
                    Canvas { ctx, size in
                        let h = hexagon(size.width / 2, size.height / 2, size.height / 2 - 2)
                        ctx.fill(h, with: .color(r.thisMonth ? medalGold.opacity(0.18) : Palette.surfaceInset))
                        ctx.stroke(h, with: .color(tint), style: StrokeStyle(lineWidth: 3, lineJoin: .round))
                    }
                    TIcon(w.icon, 22, tint)
                }.scaleEffect(max(0.001, t))
            }.frame(width: 64, height: 64).padding(.bottom, 6)
            ValueUnit(w.value, w.unit, 18)
            Caption(w.name, Palette.textPrimary)
            Caption(dayAndMonth(r.best.day), tint, bold: r.thisMonth)
        }
        .padding(.vertical, 14).padding(.horizontal, 10).frame(maxWidth: .infinity, maxHeight: .infinity)
        .background(NoopPanelSurface(cornerRadius: TM.cardRadius))
    }
}

/// A trophy that floats a little, with bits of paper around it.
private struct TrophyPicture: View {
    var body: some View {
        Pulse(ms: 5_000) { phase in Canvas { ctx, size in draw(ctx, size, phase) } }.accessibilityHidden(true)
    }

    private func draw(_ ctx: GraphicsContext, _ size: CGSize, _ phase: CGFloat) {
        let cream = Color(hex: "#FFF3D1")
        let brown = Color(hex: "#7A4A00")
        let red = Color(hex: "#FF5D6C")
        let blue = Color(hex: "#4A63F0")
        let k = size.height / 136
        let left = size.width - 138 * k
        func paper(_ x: CGFloat, _ y: CGFloat, _ turn: Double, _ c: Color, _ delay: CGFloat) {
            var l = ctx
            l.translateBy(x: left + x * k, y: y * k)
            l.rotate(by: .degrees(turn))
            l.fill(capsule(0, 0, 9 * k, 5 * k, 1.5 * k), with: .color(c.opacity(0.55 + 0.45 * Double(abs(sin((phase * 2 + delay) * .pi))))))
        }
        paper(-34, 22, 20, .white, 0); paper(-10, 92, -30, red, 0.4); paper(112, 26, 40, blue, 0.8)
        paper(118, 104, -15, .white, 0.2); paper(-48, 70, 60, blue, 1.1); paper(-18, 52, 10, brown, 0.6)
        let dy = 14 * k + sin(phase * 2 * .pi) * 3 * k
        func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: left + x * k, y: dy + y * k) }
        let handles = Path { h in
            h.move(to: p(34, 22)); h.addLine(to: p(18, 22)); h.addCurve(to: p(38, 56), control1: p(18, 42), control2: p(24, 54))
            h.move(to: p(86, 22)); h.addLine(to: p(102, 22)); h.addCurve(to: p(82, 56), control1: p(102, 42), control2: p(96, 54))
        }
        ctx.stroke(handles, with: .color(brown), style: StrokeStyle(lineWidth: 7 * k, lineCap: .round, lineJoin: .round))
        ctx.fill(Path { b in
            b.move(to: p(32, 12)); b.addLine(to: p(88, 12)); b.addLine(to: p(88, 38))
            b.addCurve(to: p(60, 70), control1: p(88, 58), control2: p(76, 70))
            b.addCurve(to: p(32, 38), control1: p(44, 70), control2: p(32, 58))
            b.closeSubpath()
        }, with: .color(cream))
        ctx.stroke(Path { s in s.move(to: p(42, 20)); s.addLine(to: p(42, 38)); s.addCurve(to: p(51, 59), control1: p(42, 48), control2: p(46, 55)) },
                   with: .color(Color(hex: "#FFC24B")), style: StrokeStyle(lineWidth: 5 * k, lineCap: .round))
        let stem = p(54, 68)
        ctx.fill(Path(CGRect(x: stem.x, y: stem.y, width: 12 * k, height: 14 * k)), with: .color(brown))
        let foot = p(35, 82)
        ctx.fill(capsule(foot.x, foot.y, 50 * k, 14 * k, 5 * k), with: .color(cream))
    }
}
