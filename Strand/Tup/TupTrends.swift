import StrandAnalytics
import StrandDesign
import SwiftUI

// Trends: how each day of the last months went, is this week or month better than the last one, what changed, what is
// usual, and the six longer metrics. Twin of the Android file TrendsTab.kt.

/// The pages a tap in Trends can open.
enum TrendsRoute: Hashable { case figure(Figure), strong, still, energy, bodyAge, nightHeart, records, helps }

// MARK: - Words for the six figures

struct FigureLook { let icon: String; let name: String; let tint: Color }

func look(_ f: Figure) -> FigureLook {
    switch f {
    case .recovery: return FigureLook(icon: "TupShield", name: T("today_metric_charge"), tint: Palette.chargeColor)
    case .sleep: return FigureLook(icon: "BedtimeOutline", name: T("nav_sleep"), tint: Palette.restColor)
    case .hrv: return FigureLook(icon: "MonitorHeartOutline", name: T("tuup_hrv"), tint: Palette.metricCyan)
    case .resting: return FigureLook(icon: "Favorite", name: T("tuup_resting"), tint: Palette.metricRose)
    case .steps: return FigureLook(icon: "TupSteps", name: T("tuup_steps"), tint: Palette.textPrimary)
    case .regularity: return FigureLook(icon: "AlarmOutline", name: T("tuup_regularity"), tint: Palette.restColor)
    }
}

func figureText(_ f: Figure, _ v: Double) -> String {
    switch f {
    case .sleep: return spanText(v)
    case .steps: return grouped(v)
    default: return "\(whole(v))"
    }
}

func figureUnit(_ f: Figure) -> String {
    switch f {
    case .hrv: return "ms"
    case .resting: return "bpm"
    case .regularity: return "%"
    default: return ""
    }
}

/// The change between two figures as they are printed, so "64 to 69" always reads "+5".
func figureDelta(_ f: Figure, _ c: TrendCompare.Change) -> (text: String, unit: String) {
    let d = Double(whole(c.now) - whole(c.before))
    switch f {
    case .sleep: return abs(d) >= 60 ? (signed(d, spanText), "") : (signed(d), "min")
    case .steps: return (signed(d, grouped), "")
    default: return (signed(d), figureUnit(f))
    }
}

func standingWord(_ s: TrendCompare.Standing) -> (text: String, color: Color) {
    switch s {
    case .normal: return (T("tuup_normal"), Palette.textSecondary)
    case .great: return (T("tuup_tr_great"), Palette.chargeColor)
    case .low: return (T("tuup_low"), Palette.statusWarning)
    case .high: return (T("tuup_high"), Palette.statusWarning)
    }
}

/// "−3 anos" from the two whole ages on screen, so the sum always closes.
func ageGap(_ body: Double, _ real: Double) -> String {
    let g = whole(body) - whole(real)
    return g == 0 ? T("tuup_tr_same_age") : abs(g) == 1 ? T("tuup_tr_one_year", signed(Double(g))) : T("tuup_tr_n_years", signed(Double(g)))
}

/// The short name and icon of a morning question; anything else in the journal keeps its own words.
func habitLook(_ question: String) -> (name: String?, icon: String) {
    switch MorningCheck.questions.firstIndex(of: question) {
    case 0: return (T("tuup_mo_ate"), "TupMeal")
    case 1: return (T("tuup_mo_alcohol"), "TupGlass")
    case 2: return (T("tuup_mo_coffee"), "TupCup")
    case 3: return (T("tuup_mo_screen"), "TupPhone")
    case 4: return (T("tuup_mo_stress"), "TupBolt")
    default: return (nil, "TupNote")
    }
}

func helperName(_ h: Helper) -> String {
    switch h.auto {
    case .moreSleep: return T("tuup_tr_habit_sleep")
    case .earlyBed: return T("tuup_tr_habit_bed")
    case .moreSteps: return T("tuup_tr_habit_steps")
    case .hardDay: return T("tuup_tr_habit_effort")
    case nil: return habitLook(h.name).name ?? NSLocalizedString(h.name, comment: "")
    }
}

// MARK: - The tab

/// Loads (or refreshes) what Trends shows, again whenever the strap brings something new.
struct TrendsLoader: ViewModifier {
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var profile: ProfileStore
    func body(content: Content) -> some View {
        content.task(id: repo.refreshSeq) { await TrendsStore.shared.refresh(repo, profile) }
    }
}

struct TupTrendsView: View {
    @ObservedObject private var store = TrendsStore.shared
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var profile: ProfileStore
    @Environment(\.tupOpen) private var open
    @State private var period = TrendsPeriod.week

    private func go(_ r: TrendsRoute) { open(.trends(r)) }

    var body: some View {
        let data = store.data
        let today = data?.today ?? Repository.logicalDayKey(Date())
        TupTabPage(title: T("nav_trends"), onRefresh: {
            await repo.refresh()
            await store.refresh(repo, profile)
        }) { Note(dayAndMonth(today)) } content: {
            if let data, !data.isEmpty {
                RecoveryMapCard(recovery: data.of(.recovery), today: data.today) {
                    MonthDays(recovery: data.of(.recovery), today: data.today) { day in
                        TodayPages.shared.requestedDay = day
                        open.tab(.today)
                    }
                }
            }
            TupSegments([TrendsPeriod.week, .month], period, label: { T($0 == .week ? "tuup_week" : "tuup_tr_month") }) { period = $0 }
            if let data, !data.isEmpty {
                let read = TrendsMath.read(data.figures, today: data.today, period: period)
                Verdict(read: read, period: period, today: data.today).id(period)
                Movers(read: read) { go(.figure($0)) }
                SectionTitle(T("tuup_tr_usual"), T("tuup_tr_usual_note"))
                UsualCard(read: read) { go(.figure($0)) }
                SectionTitle(T("tuup_tr_metrics"))
                SixTiles(data: data, onOpen: go)
                HelpCard(data: data) { go(.helps) }
            } else {
                PageEmpty("TupRise", Palette.chargeColor, loading: data == nil, T("tuup_tr_empty"))
            }
        }.modifier(TrendsLoader())
    }
}

struct SectionTitle: View {
    let title: String
    var note = ""
    init(_ title: String, _ note: String = "") { self.title = title; self.note = note }
    var body: some View {
        HStack(spacing: 0) {
            Text(title).nt(.title2).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
            if !note.isEmpty { Caption(note).fixedSize() }
        }.padding(.horizontal, 2).padding(.top, 8)
    }
}

// MARK: - Better or worse

private struct Verdict: View {
    let read: TrendsRead
    let period: TrendsPeriod
    let today: String
    @Environment(\.colorScheme) private var scheme

    var body: some View {
        let better = read.better.count
        let worse = read.worse.count
        let same = read.same.count
        let known = read.compared >= 3
        let up = known && better > worse
        let down = known && worse > better
        let word = T(!known ? "tuup_tr_gathering" : up ? "tuup_tr_improving" : down ? "tuup_tr_falling" : "tuup_tr_steady")
        let against = period == .week ? T("tuup_tr_vs_last_week") : T("tuup_tr_vs_month", monthName(DayKey.month(today, -1)))
        // On black the card stays black and the word carries the colour.
        let black = scheme == .dark
        let fill = black ? Palette.surfaceRaised : Color(hex: up ? "#006B2B" : down ? "#6B4A12" : "#2B3140")
        let wordInk = !black ? Color.white : up ? Palette.statusPositive : down ? Palette.statusWarning : Palette.textPrimary
        let noteInk = black ? Palette.textSecondary : Color(hex: "#DDEBE5")
        VStack(alignment: .leading, spacing: 0) {
            Text(against).nt(.subhead, noteInk).lineLimit(1)
            Text(word).nt(.number(31), wordInk).lineLimit(1)
            if known {
                let colors = Array(repeating: Color.white, count: better) + Array(repeating: Color(hex: "#9DB8AE"), count: same) + Array(repeating: Color(hex: "#FFC24B"), count: worse)
                HStack(spacing: 4) {
                    ForEach(Array(colors.enumerated()), id: \.offset) { i, c in
                        Reveal(ms: 350, delay: 300 + Double(i) * 110) { g in RoundedRectangle(cornerRadius: 4).fill(c).scaleEffect(x: max(0.001, g), anchor: .leading) }.frame(height: 8)
                    }
                }.padding(.top, 14)
                HStack(spacing: 0) {
                    let words = [(better, "tuup_tr_one_better", "tuup_tr_n_better"), (same, "tuup_tr_one_same", "tuup_tr_n_same"), (worse, "tuup_tr_one_worse", "tuup_tr_n_worse")].filter { $0.0 > 0 }
                    ForEach(Array(words.enumerated()), id: \.offset) { i, w in
                        if i > 0 { Spacer(minLength: 0) }
                        Caption(w.0 == 1 ? T(w.1) : T(w.2, w.0), .white, bold: true)
                    }
                }.padding(.top, 12)
            } else {
                Text(T("tuup_tr_gathering_note")).nt(.subhead, noteInk).fixedSize(horizontal: false, vertical: true).padding(.top, 6)
            }
        }
        .padding(TM.cardPadding).frame(maxWidth: .infinity, alignment: .leading)
        .background(alignment: .topTrailing) {
            if known { arrow(up, down, (black ? wordInk : .white).opacity(0.22)).frame(width: 112, height: 64).padding(.trailing, 11).padding(.top, 5) }
        }
        .background(RoundedRectangle(cornerRadius: TM.cardRadius).fill(fill))
        .clipShape(RoundedRectangle(cornerRadius: TM.cardRadius))
    }

    /// The arrow in the free top right corner, above the bar.
    private func arrow(_ up: Bool, _ down: Bool, _ ink: Color) -> some View {
        Reveal(ms: 1300, delay: 150) { t in
            Canvas { ctx, _ in
                func p(_ x: CGFloat, _ y: CGFloat) -> CGPoint { CGPoint(x: 7 + 98 * x, y: 9 + 46 * (down ? 1 - y : y)) }
                let pen = StrokeStyle(lineWidth: 7, lineCap: .round, lineJoin: .round)
                let points = up || down ? [p(0, 1), p(0.26, 0.72), p(0.46, 0.86), p(0.74, 0.3), p(1, 0.02)] : [p(0, 0.9), p(0.97, 0.9)]
                let line = Path { $0.addLines(points) }
                ctx.drawLayer { l in
                    l.opacity = 1
                    var shape = line.trimmedPath(from: 0, to: max(0.001, t)).strokedPath(pen)
                    if t > 0.9 && (up || down) { shape = shape.union(Path { $0.addLines([p(0.8, 0), p(1, 0.02), p(0.97, 0.5)]) }.strokedPath(pen)) }
                    l.fill(shape, with: .color(ink))
                }
            }
        }.accessibilityHidden(true)
    }
}

private func beforeNow(_ f: Figure, _ c: TrendCompare.Change) -> String { "\(figureText(f, c.before)) \u{2192} \(figureText(f, c.now))" }

private struct Movers: View {
    let read: TrendsRead
    let onOpen: (Figure) -> Void
    var body: some View {
        let up = Array(read.better.prefix(3))
        if !up.isEmpty {
            HStack(spacing: TM.gap) {
                ForEach(up, id: \.figure) { r in
                    if let c = r.change {
                        let l = look(r.figure)
                        let d = figureDelta(r.figure, c)
                        TileButton(padding: 12, action: { onOpen(r.figure) }) {
                            HStack(spacing: 0) {
                                TIcon(l.icon, 18, l.tint)
                                Spacer(minLength: 0)
                                TrendGlyph(trend: c.delta > 0 ? .up : .down, color: Palette.chargeColor)
                            }.padding(.bottom, 8)
                            ValueUnit(d.text, d.unit, 19, Palette.chargeColor)
                            Text(l.name).nt(.caption).lineLimit(1)
                            Text(beforeNow(r.figure, c)).nt(NT.caption.scaled(0.92), Palette.textSecondary).lineLimit(1).minimumScaleFactor(0.8)
                        }
                    }
                }
            }.fixedSize(horizontal: false, vertical: true)
        }
        ForEach(Array(read.worse.prefix(2)), id: \.figure) { r in
            if let c = r.change {
                let d = figureDelta(r.figure, c)
                TapCard({ onOpen(r.figure) }) {
                    HStack(spacing: 0) {
                        TileIcon(look(r.figure).icon, Palette.statusWarning, 40)
                        VStack(alignment: .leading, spacing: 0) {
                            Text(r.figure == .steps ? T("tuup_tr_steps_a_day") : look(r.figure).name).nt(NT.body.bold()).lineLimit(1)
                            Caption(beforeNow(r.figure, c))
                        }.frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 12)
                        ValueUnit(d.text, d.unit, 19, Palette.statusWarning)
                        TrendGlyph(trend: c.delta > 0 ? .up : .down, color: Palette.statusWarning).padding(.leading, 8)
                    }
                }
            }
        }
    }
}

/// A tight card that fills the height of its row and answers to a tap.
struct TileButton<Content: View>: View {
    var padding: CGFloat = 14
    let action: () -> Void
    @ViewBuilder let content: () -> Content
    var body: some View {
        Button(action: action) {
            VStack(alignment: .leading, spacing: 0, content: content)
                .padding(padding).frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)
                .background(NoopPanelSurface(cornerRadius: TM.cardRadius)).contentShape(Rectangle())
        }.buttonStyle(TupPress())
    }
}

// MARK: - Your usual

private struct UsualCard: View {
    let read: TrendsRead
    let onOpen: (Figure) -> Void
    var body: some View {
        TCard {
            ForEach(Array(read.figures.enumerated()), id: \.element.figure) { i, r in
                if i > 0 { RowLine() }
                Button { onOpen(r.figure) } label: { row(r) }.buttonStyle(.plain)
            }
        }
    }

    private func row(_ r: FigureRead) -> some View {
        let l = look(r.figure)
        let word: (text: String, color: Color)? = {
            guard let now = r.now, let usual = r.usual else { return nil }
            return standingWord(TrendCompare.standing(now, usual, higherIsBetter: r.figure.rule.higherIsBetter))
        }()
        return HStack(spacing: 0) {
            TIcon(l.icon, 17, Palette.textSecondary).padding(.trailing, 9)
            Text(l.name).nt(.subhead).lineLimit(1).frame(width: 94, alignment: .leading)
            Group {
                if let now = r.now, let usual = r.usual, let word {
                    RangeBar(at: CGFloat(usual.position(now)), usual: 0.333...0.667, color: word.color == Palette.textSecondary ? Palette.textPrimary : word.color)
                } else { Color.clear.frame(height: 1) }
            }.frame(maxWidth: .infinity)
            ValueUnit(r.now.map { figureText(r.figure, $0) } ?? T(r.figure == .recovery ? "tuup_cal_title" : "tuup_waiting"), r.now == nil ? "" : figureUnit(r.figure), 15.5)
                .frame(width: 76, alignment: .trailing)
            Text(word?.text ?? "").nt(NT.caption.bold(), word?.color ?? Palette.textSecondary).lineLimit(1).minimumScaleFactor(0.8).frame(width: 50, alignment: .trailing)
        }.frame(height: 50).contentShape(Rectangle())
    }
}

// MARK: - The month

private struct MonthDays: View {
    let recovery: [String: Double]
    let today: String
    let onOpenDay: (String) -> Void
    var body: some View {
        let month = DayKey.month(today)
        let bounds = DayKey.bounds(month: month)
        let lead = DayKey.weekday(bounds.first) - 1
        let count = DayMapMath.days(bounds.first, bounds.last) + 1
        let cells: [String?] = Array(repeating: nil, count: lead) + (0..<count).map { DayKey.shift(bounds.first, $0) }
        let rows = stride(from: 0, to: cells.count, by: 7).map { Array(cells[$0..<min($0 + 7, cells.count)]) }
        VStack(spacing: 6) {
            HStack(spacing: 6) {
                ForEach(0..<7, id: \.self) { i in Text(dayLetter(dayDate(DayKey.shift("2024-01-01", i)))).nt(.caption, Palette.textSecondary).frame(maxWidth: .infinity) }
            }
            ForEach(Array(rows.enumerated()), id: \.offset) { _, week in
                HStack(spacing: 6) {
                    ForEach(0..<7, id: \.self) { i in
                        if i < week.count, let d = week[i] { cell(d) } else { Color.clear.frame(maxWidth: .infinity).frame(height: 38) }
                    }
                }
            }
        }
    }

    private func cell(_ d: String) -> some View {
        let score = recovery[d].map { $0.rounded() }
        let n = Int(d.suffix(2)) ?? 0
        let shape = RoundedRectangle(cornerRadius: 10)
        return Button { onOpenDay(d) } label: {
            Reveal(ms: 420, delay: Double(n) * 22) { t in
                ZStack {
                    if let score {
                        shape.fill(recoveryTone(score))
                        Text("\(whole(score))").nt(NT.captionNumber.bold(), recoveryTone(score).ink)
                    } else {
                        shape.strokeBorder(Palette.hairline, lineWidth: 1)
                        Text("\(n)").nt(.captionNumber, Palette.textTertiary)
                    }
                    if d == today { shape.strokeBorder(Palette.textPrimary, lineWidth: 2) }
                }.scaleEffect(0.7 + 0.3 * t).opacity(t)
            }.frame(maxWidth: .infinity).frame(height: 38).contentShape(Rectangle())
        }
        .buttonStyle(.plain).disabled(d > today)
        .accessibilityLabel(dayAndMonth(d) + (score.map { ", \(whole($0))" } ?? ""))
    }
}

// MARK: - The six metrics

private struct SixTiles: View {
    let data: TrendsData
    let onOpen: (TrendsRoute) -> Void
    var body: some View {
        let m = data.minutes
        let waiting = T("tuup_waiting")
        VStack(spacing: TM.gap) {
            HStack(spacing: TM.gap) {
                let known = m?.strongWeek(0).compactMap { $0 } ?? []
                let points: Int? = known.isEmpty ? nil : known.reduce(0) { $0 + $1.points }
                Tile("TupFlame", T("tuup_tr_strong"), Palette.effortColor, points.map(String.init) ?? waiting, points == nil ? "" : T("tuup_out_of", DayMetrics.weeklyGoal), { onOpen(.strong) }) {
                    FillBar(Double(points ?? 0) / Double(DayMetrics.weeklyGoal), Palette.effortColor)
                }
                let s = m?.still
                let hours = s?.movingByHour ?? []
                Tile("TupSeat", T("tuup_tr_still"), Palette.statusWarning, s.map { spanText(Double($0.still)) } ?? waiting,
                     s?.longest.map { T("tuup_tr_longest_short", spanText(Double($0.minutes))) } ?? "", { onOpen(.still) }) {
                    if hours.isEmpty { FillBar(0, Palette.statusWarning) } else {
                        SlimBars(values: hours.map { $0.map { Double($0) / 45 } }, color: { (hours[$0] ?? 0) >= DayMetrics.movingHourMinutes ? Palette.chargeColor : Palette.statusWarning }, height: 16)
                    }
                }
            }.fixedSize(horizontal: false, vertical: true)
            HStack(spacing: TM.gap) {
                let e = m?.energyToday
                Tile("TupBattery", T("tuup_tr_energy"), energyCyan, e.map { "\(whole($0.now))" } ?? waiting, e == nil ? "" : T("tuup_out_of", 100), { onOpen(.energy) }) {
                    FillBar((e?.now ?? 0) / 100, energyCyan, height: 13)
                }
                let b = m?.bodyAge?.result
                Tile("TupRings", T("tuup_tr_body_age"), Palette.sleepREM, b.map { "\(whole($0.body))" } ?? waiting,
                     m?.bodyAge?.settling != nil ? T("tuup_cal_short") : b.map { ageGap($0.body, $0.real) } ?? "", { onOpen(.bodyAge) }) { AgeRuler(body: b?.body, real: b?.real) }
            }.fixedSize(horizontal: false, vertical: true)
            HStack(spacing: TM.gap) {
                let n = m?.night
                Tile("Favorite", T("tuup_tr_asleep_short"), Palette.metricRose, n.map { "\(whole($0.asleepBpm))" } ?? waiting, n.map { signed(-$0.dropPct) + "%" } ?? "", { onOpen(.nightHeart) }) {
                    if let n { MiniLine(n.curve.map(\.v), Palette.metricRose).frame(height: 16) } else { FillBar(0, Palette.metricRose) }
                }
                let fresh = data.records.filter(\.thisMonth).count
                Tile("TupTrophy", T("tuup_tr_records"), medalGold, data.records.isEmpty ? waiting : "\(fresh)", data.records.isEmpty ? "" : T("tuup_tr_in_month"), { onOpen(.records) }) {
                    Canvas { ctx, size in
                        let r = size.height / 2
                        for i in 0..<6 { ctx.fill(hexagon(r + CGFloat(i) * 20, r, r), with: .color(i < fresh ? medalGold : Palette.surfaceInset)) }
                    }.frame(height: 14).accessibilityHidden(true)
                }
            }.fixedSize(horizontal: false, vertical: true)
        }
    }
}

private struct Tile<Foot: View>: View {
    let icon: String
    let name: String
    let tint: Color
    let value: String
    let side: String
    let action: () -> Void
    @ViewBuilder let foot: () -> Foot
    init(_ icon: String, _ name: String, _ tint: Color, _ value: String, _ side: String, _ action: @escaping () -> Void, @ViewBuilder foot: @escaping () -> Foot) {
        self.icon = icon; self.name = name; self.tint = tint; self.value = value; self.side = side; self.action = action; self.foot = foot
    }
    var body: some View {
        TileButton(action: action) {
            HStack(spacing: 0) {
                TIcon(icon, 17, tint).padding(.trailing, 7)
                Text(name).nt(NT.subhead.bold()).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                Chevron()
            }
            HStack(spacing: 0) {
                ValueUnit(value, "", 22).frame(maxWidth: .infinity, minHeight: 28, alignment: .leading)
                Text(side).nt(NT.caption.bold(), tint).lineLimit(1).minimumScaleFactor(0.8)
            }.padding(.top, 6).padding(.bottom, 10)
            foot().frame(maxWidth: .infinity, minHeight: 16, alignment: .leading)
        }
    }
}

/// Years side by side: the tall purple mark is the body's age, the tall white one the real age.
private struct AgeRuler: View {
    let body_: Double?
    let real: Double?
    init(body: Double?, real: Double?) { body_ = body; self.real = real }
    var body: some View {
        Canvas { ctx, size in
            let n = 21
            let mid = body_.flatMap { b in real.map { whole((b + $0) / 2) } } ?? 0
            for i in 0..<n {
                let year = mid - n / 2 + i
                var mark: Color?
                if let b = body_, let r = real { mark = year == whole(b) ? Palette.sleepREM : year == whole(r) ? Palette.textPrimary : nil }
                let h = mark != nil ? size.height : size.height / 2
                ctx.fill(capsule((size.width - 2) * CGFloat(i) / CGFloat(n - 1), size.height - h, 2, h, 1), with: .color(mark ?? Palette.hairlineStrong))
            }
        }.frame(height: 16).accessibilityHidden(true)
    }
}

// MARK: - What helps

private struct HelpCard: View {
    let data: TrendsData
    let onOpen: () -> Void
    var body: some View {
        let need = TrendsMath.helpDays
        let left = need - data.helpDays
        let waiting = data.helpers.isEmpty && left > 0
        TapCard(onOpen) {
            HStack(spacing: 0) {
                TileIcon("TupRise", Palette.chargeColor, 40)
                VStack(alignment: .leading, spacing: 0) {
                    Text(T("tuup_tr_helps")).nt(NT.body.bold()).lineLimit(1)
                    Caption(!waiting ? T(data.helpers.isEmpty ? "tuup_tr_helps_none" : "tuup_tr_helps_note") : left > 1 ? T("tuup_tr_days_missing", left) : T("tuup_tr_day_missing"))
                }.frame(maxWidth: .infinity, alignment: .leading).padding(.leading, 12)
                if waiting { ValueUnit("\(data.helpDays)", T("tuup_out_of", need), 19) }
                Chevron()
            }
            if waiting { FillBar(Double(data.helpDays) / Double(need), Palette.chargeColor).padding(.top, 12) } else {
                ForEach(Array(data.helpers.enumerated()), id: \.offset) { i, h in
                    if i == 0 { Color.clear.frame(height: 6) } else { RowLine() }
                    HStack(spacing: 12) {
                        Text(helperName(h)).nt(.subhead).lineLimit(2).multilineTextAlignment(.leading).frame(maxWidth: .infinity, alignment: .leading)
                        Text(signed(h.delta)).nt(.number(17), h.delta > 0 ? Palette.chargeColor : Palette.statusWarning)
                    }.frame(minHeight: 44)
                }
            }
        }
    }
}
