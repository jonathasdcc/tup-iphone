import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// "Why this number": the card under each score that lists what it was made of. The points come from
// ScoreReasons and always add up to the number above; these pieces only draw them.
// Twin of the Android WhyCards.kt.

private let restOfDay = Color(hex: "#9A6A52")

private func signed(_ n: Int) -> String { n > 0 ? "+\(n)" : n < 0 ? "\u{2212}\(-n)" : "0" }

private struct WhyCard<Content: View>: View {
    let score: String
    let side: String
    @ViewBuilder let content: () -> Content
    var body: some View {
        TCard {
            CardHead(T("tuup_wy_title", score)) { Note(side) }
            content()
        }
    }
}

/// Name over its value, the shared left half of every row.
private struct NameValue: View {
    let name: String
    let value: String?
    var bold = false
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Text(name).nt(bold ? .headline : .body).lineLimit(1)
            if let value { Note(value) }
        }
    }
}

/// A line inside an opened row.
private struct WhyFact: View {
    let name: String
    let value: String
    init(_ name: String, _ value: String) { self.name = name; self.value = value }
    var body: some View {
        HStack(spacing: 0) {
            Note(name).frame(maxWidth: .infinity, alignment: .leading)
            Text(value).nt(NT.bodyNumber.bold()).lineLimit(1)
        }
    }
}

/// A row that opens to its details; `read` is what a screen reader says for it.
private struct OpenRow<Row: View, Details: View>: View {
    let open: Bool
    let read: String
    let indent: CGFloat
    let onToggle: () -> Void
    @ViewBuilder let row: () -> Row
    @ViewBuilder let details: () -> Details
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { withAnimation(.easeInOut(duration: 0.24)) { onToggle() } } label: {
                row().frame(maxWidth: .infinity, minHeight: 56, alignment: .leading).contentShape(Rectangle())
            }.buttonStyle(.plain).accessibilityLabel(read)
            if open {
                VStack(alignment: .leading, spacing: 9, content: details).padding(.leading, indent).padding(.bottom, 14)
                    .transition(.opacity)
            }
        }.clipped()
    }
}

private struct PointsText: View {
    let text: String
    let color: Color
    init(_ text: String, _ color: Color) { self.text = text; self.color = color }
    var body: some View { Text(text).nt(.number(18), color).lineLimit(1).fixedSize().frame(width: 46, alignment: .trailing) }
}

// MARK: - Recovery

private typealias Input = ScoreReasons.RecoveryInput

private func lookOf(_ input: Input) -> (icon: String, name: String, key: String) {
    switch input {
    case .hrv: return ("MonitorHeartOutline", "tuup_hrv", "hrv")
    case .resting: return ("Favorite", "tuup_resting", "rhr")
    case .sleep: return ("BedtimeOutline", "nav_sleep", "rest")
    case .breath: return ("TupBreath", "today_metric_respiratory", "resp")
    case .skin: return ("TupThermo", "tuup_skin", "skin")
    }
}

func signedDecimal(_ v: Double) -> String { String(format: "%+.1f", locale: AppLanguage.activeLocale, v) }

private func figure(_ input: Input, _ v: Double) -> String {
    switch input {
    case .hrv: return "\(Int(v.rounded())) ms"
    case .resting: return "\(Int(v.rounded())) bpm"
    case .sleep: return "\(Int(v.rounded()))"
    case .breath: return "\(oneDecimal(v)) rpm"
    case .skin: return (abs(v) < 0.05 ? oneDecimal(0) : signedDecimal(v)) + " \u{b0}C"
    }
}

private func verdict(_ p: ScoreReasons.RecoveryPart) -> String {
    let points = p.points ?? 0
    let over = (p.value ?? 0) > (p.usual ?? 0)
    let place: String
    if points == 0 { place = T(p.input == .sleep ? "tuup_wy_night_near" : "tuup_wy_near") }
    else if p.input == .sleep { place = T(over ? "tuup_wy_night_above" : "tuup_wy_night_below") }
    else if p.input == .skin { place = T(over ? "tuup_wy_warmer" : "tuup_wy_cooler") }
    else { place = T(over ? "tuup_wy_above" : "tuup_wy_below") }
    return points == 0 ? place : T(points > 0 ? "tuup_wy_helped" : "tuup_wy_hurt", place)
}

private let trackShare: CGFloat = 1.05

/// One step of the climb: the stretch between two scores on a scale shared by every row of the card.
private struct Step: View {
    let from: Int
    let to: Int
    let scale: ClosedRange<Int>
    let color: Color
    let order: Int
    var body: some View {
        Reveal(ms: 450, delay: Double(120 + order * 130)) { t in
            Canvas { ctx, size in
                func x(_ v: Int) -> CGFloat { size.width * CGFloat(v - scale.lowerBound) / CGFloat(max(1, scale.upperBound - scale.lowerBound)) }
                ctx.fill(capsule(0, 0, size.width, size.height, 3), with: .color(Palette.surfaceInset))
                if from == to { ctx.fill(capsule(x(from) - 1.5, 0, 3, size.height, 3), with: .color(color)) } else {
                    // A single point still shows, growing the way the score moved.
                    let w = max(4, abs(x(to) - x(from))) * t
                    ctx.fill(capsule(to > from ? x(from) : x(from) - w, 0, w, size.height, 3), with: .color(color))
                }
            }
        }.frame(height: 10).accessibilityHidden(true)
    }
}

private struct EndRow: View {
    let name: String
    let sub: String?
    let score: Int
    let scale: ClosedRange<Int>
    let color: Color
    let order: Int
    var body: some View {
        WRow {
            Color.clear.frame(width: 28, height: 1)
            NameValue(name: name, value: sub, bold: true).weight()
            Color.clear.frame(width: 10, height: 1)
            Step(from: scale.lowerBound, to: score, scale: scale, color: color, order: order).weight(trackShare)
            PointsText("\(score)", Palette.textPrimary)
        }.frame(minHeight: 52).accessibilityElement(children: .combine)
    }
}

/// From a usual night to tonight's Recovery, one input at a time. `hidden` are inputs this strap never gives.
struct RecoveryWhyCard: View {
    let why: ScoreReasons.Recovery
    let hidden: Set<ScoreReasons.RecoveryInput>
    let onOpenMetric: (String) -> Void
    @State private var open: ScoreReasons.RecoveryInput?

    var body: some View {
        let parts = why.parts.filter { $0.points != nil || !hidden.contains($0.input) }
        let known = parts.filter { $0.points != nil }.count
        let stops = parts.reduce(into: [why.start]) { $0.append($0[$0.count - 1] + ($1.points ?? 0)) }
        let scale = max(0, (stops.min() ?? 0) - 8)...min(100, (stops.max() ?? 0) + 8)
        WhyCard(score: "\(why.total)", side: known < parts.count ? T("tuup_wy_measured", known, parts.count) : T("tuup_wy_tap")) {
            EndRow(name: T("tuup_wy_start"), sub: T("tuup_wy_start_sub"), score: why.start, scale: scale, color: Palette.textTertiary, order: 0).padding(.top, 6)
            ForEach(Array(parts.enumerated()), id: \.element.input) { i, p in
                RowLine()
                part(p, from: stops[i], to: stops[i + 1], scale: scale, order: i + 1)
            }
            RowLine()
            EndRow(name: T("tuup_wy_total"), sub: nil, score: why.total, scale: scale, color: Palette.recoveryColor(Double(why.total)), order: parts.count + 1)
        }
    }

    @ViewBuilder private func part(_ p: ScoreReasons.RecoveryPart, from: Int, to: Int, scale: ClosedRange<Int>, order: Int) -> some View {
        let look = lookOf(p.input)
        let name = T(look.name)
        if let points = p.points, let value = p.value, let usual = p.usual, let weight = p.weight {
            let color = points > 0 ? Palette.chargeColor : points < 0 ? Palette.statusWarning : Palette.textSecondary
            OpenRow(open: open == p.input, read: T("tuup_wy_points_read", "\(name), \(figure(p.input, value))", signed(points)), indent: 28,
                    onToggle: { open = open == p.input ? nil : p.input }) {
                WRow {
                    TIcon(look.icon, 18, Palette.textSecondary).padding(.trailing, 10)
                    NameValue(name: name, value: figure(p.input, value)).weight()
                    Color.clear.frame(width: 10, height: 1)
                    Step(from: from, to: to, scale: scale, color: color, order: order).weight(trackShare)
                    PointsText(signed(points), color)
                }
            } details: {
                WhyFact(T(p.input == .sleep ? "tuup_wy_good_night" : "tuup_wy_start"), figure(p.input, usual))
                WhyFact(T("tuup_wy_weight"), "\(Int((weight * 100).rounded()))%")
                Text(verdict(p)).nt(NT.subhead.bold(), color)
                Button { onOpenMetric(look.key) } label: {
                    HStack(spacing: 0) {
                        Note(T("tuup_wy_history")).frame(maxWidth: .infinity, alignment: .leading)
                        Chevron()
                    }.padding(.vertical, 6).contentShape(Rectangle())
                }.buttonStyle(.plain)
            }
        } else {
            HStack(spacing: 10) {
                TIcon(look.icon, 18, Palette.textTertiary)
                Text(name).nt(.body, Palette.textSecondary).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                Note(T("tuup_wy_out"))
            }.frame(minHeight: 56)
        }
    }
}

/// The first nights: how many are in, and what changes once there are `need`.
struct LearningCard: View {
    let nights: Int
    var need: Int = Baselines.minNightsRecovery
    var note: String = T("tuup_cal_recovery")
    var body: some View {
        let left = max(1, need - nights)
        TCard {
            CardHead(T("tuup_cal_title")) { Note(left == 1 ? T("tuup_wy_nights_left_one") : T("tuup_wy_nights_left_many", left)) }
            HStack(spacing: need > 7 ? 3 : 6) {
                ForEach(0..<need, id: \.self) { i in
                    RoundedRectangle(cornerRadius: 4).fill(i < nights ? Palette.chargeColor : Palette.surfaceInset).frame(height: 8)
                }
            }.padding(.top, 14).padding(.bottom, 12)
            Text(note).nt(.subhead, Palette.textSecondary)
        }
    }
}

// MARK: - Effort

/// Where the day's Effort came from: by hour, then by moment or by heart zone.
struct EffortWhyCard: View {
    let load: ScoreReasons.Load
    let workouts: [WorkoutRow]
    let shown: Double
    let unit: Double
    let number: (Double) -> String
    let onOpenWorkout: (WorkoutRow) -> Void
    @State private var byZone = false

    private func spanColor(_ i: Int?) -> Color {
        guard let i else { return restOfDay }
        return i == load.spans.indices.max { load.spans[$0] < load.spans[$1] } ? Palette.effortColor : Palette.metricAmber
    }

    var body: some View {
        WhyCard(score: number(shown), side: T("tuup_wy_per_hour")) {
            HourBars(load: load, colors: load.hourSpan.map { spanColor($0) }).padding(.top, 14)
            DayHours().padding(.top, 7)
            TupSegments([false, true], byZone, label: { T($0 ? "tuup_zones" : "tuup_wy_moments") }) { byZone = $0 }
                .padding(.top, 14).padding(.bottom, 6)
            if byZone { zones } else { moments }
            let guessed = load.estimated / load.total * shown
            if guessed >= unit / 2 {
                RowLine()
                FigureRow(name: T("tuup_wy_unread"), sub: nil, value: number(guessed))
            }
            RowLine()
            FigureRow(name: T(load.peakBrief ? "tuup_wy_peak_brief" : "tuup_wy_peak"), sub: clockOf(load.peak.ts), value: "\(load.peak.bpm)")
        }
    }

    @ViewBuilder private var moments: some View {
        let points = ScoreReasons.points(load.spans + [load.rest], load: load.total, shown: shown, unit: unit)
        let top = points.max() ?? 0
        ForEach(Array(workouts.enumerated()), id: \.offset) { i, w in
            if i < points.count - 1 {
                Button { onOpenWorkout(w) } label: {
                    PointsBar(name: WorkoutSource.displaySport(w.sport), sub: "\(minutesOf(w)) min", points: points[i], top: top, color: spanColor(i), number: number) {
                        TileIcon(tupSportIcon(w.sport), spanColor(i), 28)
                    }
                }.buttonStyle(.plain)
                RowLine()
            }
        }
        PointsBar(name: T("tuup_wy_rest_day"), sub: T("tuup_wy_rest_day_sub"), points: points.last ?? 0, top: top, color: restOfDay, number: number) {
            TileIcon("HomeOutline", restOfDay, 28)
        }
    }

    @ViewBuilder private var zones: some View {
        let points = ScoreReasons.points(load.zones, load: load.total, shown: shown, unit: unit)
        let top = points.max() ?? 0
        let colors = [Palette.textTertiary, Palette.zone1, Palette.zone2, Palette.zone3, Palette.zone4, Palette.zone5]
        ForEach((0...5).reversed(), id: \.self) { z in
            let m = load.zoneMinutes[z]
            PointsBar(name: T(["tuup_wy_below_zone", "tuup_zone_1", "tuup_zone_2", "tuup_zone_3", "tuup_zone_4", "tuup_zone_5"][z]),
                      sub: m >= 60 ? spanText(m) : "\(Int(m.rounded())) min", points: points[z], top: top, color: colors[z], number: number) {
                Text(z == 0 ? "\u{2013}" : "\(z)").nt(NT.captionNumber.bold(.bold), Color(hex: "#0B0C0F")).frame(width: 28, height: 28)
                    .background(RoundedRectangle(cornerRadius: 8).fill(colors[z]))
            }
            if z > 0 { RowLine() }
        }
    }
}

func minutesOf(_ w: WorkoutRow) -> Int { Int(((w.durationS ?? Double(w.endTs - w.startTs)) / 60).rounded()) }

/// A quiet line under the points: what it is, when, and the figure.
private struct FigureRow: View {
    let name: String
    let sub: String?
    let value: String
    var body: some View {
        HStack(spacing: 0) {
            Note(name).frame(maxWidth: .infinity, alignment: .leading)
            if let sub { Note(sub).padding(.trailing, 12) }
            Text(value).nt(NT.bodyNumber.bold())
        }.frame(minHeight: 44).accessibilityElement(children: .combine)
    }
}

/// Twenty-four columns, one for each hour.
private struct HourBars: View {
    let load: ScoreReasons.Load
    let colors: [Color]
    var body: some View {
        let top = max(load.hours.map { $0.real + $0.guessed }.max() ?? 0, 1e-9)
        Reveal(ms: 800) { t in
            Canvas { ctx, size in
                let gap: CGFloat = 3
                let w = (size.width - gap * 23) / 24
                let least: CGFloat = 3
                for (h, v) in load.hours.enumerated() {
                    let x = CGFloat(h) * (w + gap)
                    let sum = v.real + v.guessed
                    if sum <= 0 { ctx.fill(capsule(x, size.height - least, w, least, 2), with: .color(Palette.surfaceInset)); continue }
                    let tall = max(least, size.height * CGFloat(sum / top)) * t
                    ctx.fill(capsule(x, size.height - tall, w, tall, 2), with: .color(colors[h]))
                }
            }
        }.frame(height: 80).accessibilityHidden(true)
    }
}

private struct PointsBar<Head: View>: View {
    let name: String
    let sub: String
    let points: Double
    let top: Double
    let color: Color
    let number: (Double) -> String
    @ViewBuilder let head: () -> Head
    var body: some View {
        WRow {
            head().padding(.trailing, 10)
            NameValue(name: name, value: sub).weight(1.15)
            Color.clear.frame(width: 10, height: 1)
            FillBar(points > 0 ? points / max(top, 1e-9) : 0, color, height: 10).weight()
            PointsText(number(points), Palette.textPrimary)
        }.frame(minHeight: 56).contentShape(Rectangle()).accessibilityElement(children: .combine)
    }
}

// MARK: - Sleep

/// The night's hundred points in their four parts, each with what it still lacked.
struct SleepWhyCard: View {
    let why: ScoreReasons.Sleep
    @State private var open: ScoreReasons.SleepInput?

    private func words(_ input: ScoreReasons.SleepInput) -> (name: String, sub: String) {
        switch input {
        case .duration: return (T("tuup_wy_duration"), T("tuup_wy_duration_sub", spanText(why.asleepMin), spanText(why.needMin)))
        case .efficiency: return (T("tuup_wy_efficiency"), T("tuup_wy_efficiency_sub", Int((why.efficiency * 100).rounded())))
        case .restorative: return (T("tuup_wy_restorative"), T("tuup_wy_restorative_sub", spanText(why.restorativeMin)))
        case .regularity:
            return (T("tuup_wy_regularity"), why.regularity.map { T("tuup_wy_regularity_sub", Int(($0 * 100).rounded())) } ?? T("tuup_wy_regularity_wait"))
        }
    }

    var body: some View {
        let colors = [Palette.sleepLight, Palette.metricCyan, Palette.sleepREM, Palette.metricAmber]
        WhyCard(score: "\(why.total)", side: T("tuup_wy_of_100")) {
            Reveal { t in
                WRow(spacing: 3) {
                    ForEach(Array(why.parts.enumerated()), id: \.offset) { i, p in
                        GeometryReader { g in
                            colors[i].frame(width: g.size.width * CGFloat(p.points) / CGFloat(max(1, p.max)) * t)
                        }
                        .frame(height: 14).background(Palette.surfaceInset).clipShape(RoundedRectangle(cornerRadius: 4))
                        .weight(CGFloat(p.max))
                    }
                }
            }.padding(.top, 14).padding(.bottom, 12).accessibilityHidden(true)
            ForEach(Array(why.parts.enumerated()), id: \.element.input) { i, p in
                RowLine()
                let w = words(p.input)
                let outOf = T("tuup_wy_of", p.max)
                OpenRow(open: open == p.input, read: T("tuup_wy_points_read", "\(w.name), \(w.sub)", "\(p.points) \(outOf)"), indent: 22,
                        onToggle: { open = open == p.input ? nil : p.input }) {
                    HStack(spacing: 0) {
                        RoundedRectangle(cornerRadius: 3).fill(colors[i]).frame(width: 10, height: 10).padding(.trailing, 12)
                        NameValue(name: w.name, value: w.sub).frame(maxWidth: .infinity, alignment: .leading)
                        ValueUnit("\(p.points)", outOf, 21)
                    }
                } details: {
                    facts(p.input)
                    WhyFact(T("tuup_wy_missing"), "\(p.max - p.points)")
                }
            }
        }
    }

    @ViewBuilder private func facts(_ input: ScoreReasons.SleepInput) -> some View {
        switch input {
        case .duration:
            if why.needMin - why.asleepMin >= 1 { WhyFact(T("tuup_wy_short"), spanText(why.needMin - why.asleepMin)) }
        case .efficiency:
            if why.efficiency > 0 { WhyFact(T("tuup_wy_awake"), "\(max(0, Int((why.asleepMin / why.efficiency - why.asleepMin).rounded()))) min") }
        case .restorative:
            WhyFact(T("tuup_wy_full_at"), spanText(why.restorativeGoalMin))
            if why.deepShort { WhyFact(T("tuup_wy_deep_short"), T("tuup_wy_deep_goal", Int((AnalyticsEngine.Rest.deepShareTarget * 100).rounded()))) }
        case .regularity:
            if why.regularity == nil { Text(T("tuup_wy_half")).nt(.subhead, Palette.textSecondary) }
        }
    }
}
