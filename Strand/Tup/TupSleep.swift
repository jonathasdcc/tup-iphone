import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// The Sleep page's own pieces: the night on top, its stages, the figures under them and the week.
// Twin of the Android SleepScreen, SleepStageBreakdownUi, SleepNightNavUi and SleepMetricDetailSheet.

// MARK: - Head

/// The alarm on the header: its time while it is set, the bare icon otherwise.
struct AlarmChip: View {
    @EnvironmentObject private var model: AppModel
    let onOpen: () -> Void
    var body: some View { AlarmTime(behavior: model.behavior, onOpen: onOpen) }
}

private struct AlarmTime: View {
    @ObservedObject var behavior: BehaviorStore
    let onOpen: () -> Void
    var body: some View {
        let minutes = behavior.smartAlarmEnabled ? behavior.smartAlarmMinutes : nil
        Button(action: onOpen) {
            HStack(spacing: 6) {
                TIcon("AlarmOutline", 19, minutes == nil ? Palette.textSecondary : Palette.restColor)
                if let minutes { Text("\(minutes / 60):" + String(format: "%02d", minutes % 60)).nt(.number(15.5)) }
            }.padding(.horizontal, 4).frame(minWidth: 40, minHeight: 40, alignment: .trailing).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityLabel(T("tuup_alarm"))
    }
}

/// Which night is on the page, with what can be done to it behind the pencil.
struct NightHeader: View {
    let title: String
    let date: String?
    let older: (() -> Void)?
    let newer: (() -> Void)?
    let onPickDate: () -> Void
    let onAdjust: (() -> Void)?
    let onAddNap: () -> Void
    let onDelete: () -> Void

    var body: some View {
        HStack(spacing: 0) {
            Color.clear.frame(width: 44, height: 1)
            Spacer(minLength: 0)
            step("ChevronLeft", "l10n_sleep_screen_previous_night_9f339047", older)
            Button(action: onPickDate) {
                VStack(spacing: 0) {
                    Text(title).nt(.headline).lineLimit(1)
                    if let date { Caption(date) }
                }.padding(.horizontal, 6).padding(.vertical, 3).frame(minWidth: 116).contentShape(Rectangle())
            }.buttonStyle(.plain)
            step("ChevronRight", "l10n_sleep_screen_next_night_7deeb06b", newer)
            Spacer(minLength: 0)
            Group {
                if let onAdjust {
                    Menu {
                        Button(action: onAdjust) { Label(T("l10n_sleep_screen_adjust_sleep_times_1e325561"), systemImage: "pencil") }
                        Button(action: onAddNap) { Label(T("l10n_sleep_screen_add_a_nap_a1b3204f"), systemImage: "plus") }
                        Button(role: .destructive, action: onDelete) { Label(T("l10n_sleep_screen_delete_this_sleep_session_6932e931"), systemImage: "trash") }
                    } label: {
                        TIcon("Edit", 18, Palette.textSecondary).frame(width: 44, height: 44).contentShape(Rectangle())
                    }.accessibilityLabel(T("l10n_sleep_screen_adjust_sleep_times_1e325561"))
                } else { Color.clear }
            }.frame(width: 44, height: 44)
        }.frame(height: 48)
    }

    private func step(_ icon: String, _ name: String, _ go: (() -> Void)?) -> some View {
        Button { go?() } label: {
            TIcon(icon, 24, go == nil ? Palette.textTertiary.opacity(0.4) : Palette.textSecondary).frame(width: 44, height: 44).contentShape(Rectangle())
        }.buttonStyle(.plain).disabled(go == nil).accessibilityLabel(T(name))
    }
}

/// The night a wake time belongs to, named by its evening.
func nightDate(wakeTs: Int) -> String {
    let key = DayKey.shift(Repository.localDayKey(Date(timeIntervalSince1970: TimeInterval(wakeTs))), -1)
    return dated("EEE", dayDate(key)) + " " + dayAndMonth(key)
}

/// Hours asleep under the moon, against the night's goal.
struct SleepHeroCard: View {
    let score: Double?
    let asleepMin: Double?
    let needMin: Double?
    let from: Int?
    let to: Int?
    private let base = Color(hex: "#0B1236")
    private let stars: [(CGFloat, CGFloat)] = [(0.80, 0.58), (0.70, 0.34), (0.77, 0.12), (0.93, 0.44), (0.66, 0.50)]

    private var part: Double {
        if let asleepMin, let needMin, needMin > 0 { return min(1, asleepMin / needMin) }
        return (score ?? 0) / 100
    }
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            if let from, let to {
                let awake = awakeMinutes(from, to, asleepMin).map { " \u{00B7} " + T("tuup_awake_min", spanShort($0)) } ?? ""
                Note("\(Night.clockString(from)) \u{2013} \(Night.clockString(to))\(awake)")
            }
            if let asleepMin {
                CountUp(asleepMin, .number(44)) { spanText($0) }
            } else { Text("\u{2013}").nt(.number(44)) }
            FillBar(part, Palette.restColor, track: Color(hex: "#24327A")).padding(.top, 12)
            HStack {
                if let needMin { figure(T("tuup_goal"), spanText(needMin)) }
                Spacer(minLength: 0)
                if let score { figure(T("tuup_score"), "\(whole(score))") }
            }.padding(.top, 11)
        }
        .padding(TM.cardPadding).frame(maxWidth: .infinity, alignment: .leading)
        .background { Pulse(ms: 4_000) { sky($0) } }
        .background(base)
        .clipShape(RoundedRectangle(cornerRadius: TM.cardRadius))
        .accessibilityElement(children: .combine)
    }

    private func figure(_ name: String, _ value: String) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 4) {
            Note(name)
            Text(value).nt(.number(15.5))
        }
    }

    private func sky(_ beat: CGFloat) -> some View {
        Canvas { ctx, size in
            let moon = CGPoint(x: size.width - 46, y: 44)
            ctx.fill(dot(moon, 17), with: .color(Palette.restColor.opacity(0.9)))
            ctx.fill(dot(CGPoint(x: moon.x + 8, y: moon.y - 6), 15), with: .color(base))
            for (i, s) in stars.enumerated() {
                let glow = 0.35 + 0.55 * abs(sin((Double(beat) + Double(i) * 0.21) * .pi))
                ctx.fill(dot(CGPoint(x: size.width * s.0, y: size.height * s.1), i % 2 == 0 ? 1.2 : 1.8), with: .color(Palette.restColor.opacity(glow)))
            }
        }.accessibilityHidden(true)
    }
}

// MARK: - Stages

func stageName(_ s: SleepStage) -> String {
    switch s {
    case .awake: return T("ios_sl_awake")
    case .light: return T("ios_sl_light")
    case .deep: return T("ios_sl_deep")
    case .rem: return "REM"
    }
}

/// The night's own hours along the bottom: both ends exact, round hours between them.
func nightTicks(_ onset: Int, _ wake: Int, most: Int) -> [(at: CGFloat, text: String)] {
    let first = (at: CGFloat(0), text: Night.clockString(onset))
    let span = Double(wake - onset)
    guard span > 0 else { return [first] }
    let target = Double(max(1, most - 2)) + 0.5
    let step = ([1, 2, 3, 4, 6, 8, 12].first { span / 3_600 / Double($0) <= target } ?? 12) * 3_600
    let offset = TimeZone.current.secondsFromGMT(for: Date(timeIntervalSince1970: TimeInterval(onset)))
    var out = [first]
    var t = ((onset + offset) / step + 1) * step - offset
    while t < wake {
        let at = Double(t - onset) / span
        if at > 0.18 && at < 0.82 { out.append((at: CGFloat(at), text: Night.clockString(t))) }
        t += step
    }
    out.append((at: 1, text: Night.clockString(wake)))
    return out
}

/// One stepped line through the night, a band at each stage's height.
struct NightSteps: View {
    let intervals: [SleepInterval]
    let onset: Int
    let wake: Int
    let filled: Bool
    let palette: SleepStagePalette
    @State private var held: CGFloat?

    init(intervals: [SleepInterval], onset: Int, wake: Int, filled: Bool, palette: SleepStagePalette) {
        self.intervals = Hypnogram.displaySmoothed(intervals.sorted { $0.start < $1.start }, minDuration: 300)
        self.onset = onset; self.wake = wake; self.filled = filled; self.palette = palette
    }

    private var span: Double { max(1, Double(wake - onset)) }
    private func rank(_ s: SleepStage) -> CGFloat {
        switch s { case .awake: return 0; case .rem: return 1; case .light: return 2; case .deep: return 3 }
    }

    var body: some View {
        let ticks = nightTicks(onset, wake, most: 6)
        VStack(spacing: 6) {
            GeometryReader { g in
                Canvas { ctx, size in draw(&ctx, size, ticks) }
                    .contentShape(Rectangle())
                    .highPriorityGesture(DragGesture(minimumDistance: 12)
                        .onChanged { v in
                            if held == nil && abs(v.translation.width) <= abs(v.translation.height) { return }
                            held = min(1, max(0, v.location.x / max(1, g.size.width)))
                        }
                        .onEnded { _ in held = nil })
            }.frame(height: 130)
            if let held {
                let sec = Double(held) * span
                let on = intervals.first { $0.start <= sec && sec < $0.end } ?? intervals.last
                HStack(spacing: 6) {
                    if let on { Caption(stageName(on.stage)) }
                    Caption(Night.clockString(onset + Int(sec)), Palette.textPrimary)
                }.frame(height: 15)
            } else {
                Canvas { ctx, size in
                    for k in ticks { label(ctx, size, k.text, .footnote, Palette.textTertiary, size.width * k.at, size.height / 2) }
                }.frame(height: 15)
            }
        }.accessibilityElement(children: .ignore).accessibilityLabel(T("tuup_stages"))
    }

    private func draw(_ ctx: inout GraphicsContext, _ size: CGSize, _ ticks: [(at: CGFloat, text: String)]) {
        let row = size.height / 4
        func y(_ s: SleepStage) -> CGFloat { row * (rank(s) + 0.5) }
        func x(_ sec: Double) -> CGFloat { min(size.width, max(0, size.width * CGFloat(sec / span))) }
        for r in 0..<4 {
            let at = row * (CGFloat(r) + 0.5)
            ctx.stroke(straight(CGPoint(x: 0, y: at), CGPoint(x: size.width, y: at)), with: .color(Palette.hairline.opacity(0.25)), lineWidth: 0.5)
        }
        for iv in intervals {
            let a = x(iv.start)
            let w = min(size.width - a, max(0.75, x(iv.end) - a))
            let top = y(iv.stage)
            let box = filled ? CGRect(x: a, y: top, width: w, height: size.height - top) : CGRect(x: a, y: top - 5, width: w, height: 10)
            ctx.fill(Path(box), with: .color(Palette.sleepStageColor(iv.stage, palette: palette)))
        }
        for (a, b) in zip(intervals, intervals.dropFirst()) {
            let at = x(b.start)
            ctx.stroke(straight(CGPoint(x: at, y: y(a.stage)), CGPoint(x: at, y: y(b.stage))), with: .color(Palette.textTertiary.opacity(0.5)), lineWidth: 0.75)
        }
        for k in ticks {
            ctx.stroke(straight(CGPoint(x: size.width * k.at, y: 0), CGPoint(x: size.width * k.at, y: size.height)), with: .color(Palette.hairline), lineWidth: 0.5)
        }
        if let held {
            ctx.stroke(straight(CGPoint(x: size.width * held, y: 0), CGPoint(x: size.width * held, y: size.height)), with: .color(Palette.textPrimary), lineWidth: 1)
        }
    }
}

/// Each stage with its share of the night and how long it lasted.
struct StageRows: View {
    let stages: Stages
    var palette: SleepStagePalette = .noop
    var body: some View {
        VStack(spacing: 12) {
            row(.awake, stages.awake)
            row(.rem, stages.rem)
            row(.light, stages.light)
            row(.deep, stages.deep)
        }
    }
    private func row(_ stage: SleepStage, _ minutes: Double) -> some View {
        let share = stages.total > 0 ? min(1, max(0, minutes / stages.total)) : 0
        let color = Palette.sleepStageColor(stage, palette: palette)
        return HStack(spacing: 10) {
            RoundedRectangle(cornerRadius: 3).fill(color).frame(width: 12, height: 12)
            Text(stageName(stage)).nt(.body).lineLimit(1).frame(width: 76, alignment: .leading)
            FillBar(share, color)
            Note("\(whole(share * 100))%").frame(width: 40, alignment: .trailing)
            Text(spanText(minutes)).nt(.number(15.5)).lineLimit(1).frame(width: 52, alignment: .trailing)
        }.accessibilityElement(children: .combine)
    }
}

/// The night's stages: the steps when its real segments are known, the shares alone otherwise.
struct StagesOfNight: View {
    let night: Night
    let style: SleepChartStyle
    let nightHR: [HRBucket]
    var body: some View {
        let real = night.realSegments.flatMap { $0.count >= 2 ? $0 : nil }
        let woken = real?.filter { $0.stage == .awake }.count ?? 0
        // The waking time is what the night's own clock leaves beside the sleep, as on the card above.
        let shown = night.stages.asleep > 0
            ? Stages(awake: Double(awakeMinutes(night.session.effectiveStartTs, night.session.endTs, night.stages.asleep) ?? 0),
                     light: night.stages.light, deep: night.stages.deep, rem: night.stages.rem)
            : night.stages
        TCard {
            CardHead(T("tuup_stages")) { if woken > 0 { Note(woken == 1 ? T("ios_awake_one") : T("tuup_awakenings", woken)) } }
            if let real {
                NightSteps(intervals: real, onset: night.session.effectiveStartTs, wake: night.session.endTs, filled: style.isFilled, palette: style.stagePalette)
                    .padding(.top, 14)
            } else if nightHR.count >= 2 {
                NightPulse(points: nightHR).padding(.top, 14)
            }
            if night.stages.total > 0 {
                StageRows(stages: shown, palette: style.stagePalette).padding(.top, 14)
            } else {
                Text(T("l10n_sleep_screen_no_stage_data_recorded_for_this_93a86806")).nt(.subhead, Palette.textTertiary).padding(.top, 12)
            }
        }
    }
}

/// The heart through a night whose stages carry no times.
private struct NightPulse: View {
    let points: [HRBucket]
    var body: some View {
        Canvas { ctx, size in
            guard let a = points.first?.ts, let b = points.last?.ts, b > a else { return }
            let low = points.map(\.bpm).min() ?? 0, high = points.map(\.bpm).max() ?? 1
            let at = points.map { p in
                CGPoint(x: size.width * CGFloat(p.ts - a) / CGFloat(b - a), y: size.height * (1 - CGFloat((p.bpm - low) / max(1, high - low))) * 0.92 + 4)
            }
            ctx.stroke(smoothPath(at), with: .color(Palette.metricRose), style: StrokeStyle(lineWidth: 2, lineCap: .round, lineJoin: .round))
        }.frame(height: 130).accessibilityHidden(true)
    }
}

/// A badge and the sentence that explains it, under the stages.
struct NightCaveat: View {
    let badge: String
    let text: String
    var tint: Color = Palette.statusWarning
    var body: some View {
        VStack(alignment: .leading, spacing: 6) {
            Text(badge).nt(NT.caption.bold(), tint).padding(.horizontal, 8).padding(.vertical, 3)
                .background(Capsule().fill(tint.opacity(0.14)))
            Text(text).nt(.caption, Palette.textTertiary).fixedSize(horizontal: false, vertical: true)
        }.padding(.horizontal, 2).frame(maxWidth: .infinity, alignment: .leading).accessibilityElement(children: .combine)
    }
}

// MARK: - Figures

/// The night in six figures, two to a row.
struct NightFigures: View {
    let model: SleepModel
    let lowest: Double?
    let breath: Bool
    let onOpen: (String) -> Void

    private func percent(_ v: Double?) -> String? { v.map { "\(whole($0))" } }
    var body: some View {
        let debt = model.sleepDebt.latest
        VStack(spacing: TM.gap) {
            pair {
                FigureCard(name: T("tuup_regularity"), value: percent(model.consistency.latest), unit: "%", series: model.consistency.series, color: Palette.chargeColor) { onOpen("consistency") }
                FigureCard(name: T("tuup_debt"), value: debt.map { spanText(abs($0)) }, unit: "", series: model.sleepDebt.series,
                           color: (debt ?? 0) > 30 ? Palette.statusWarning : Palette.chargeColor) { onOpen("sleep_debt") }
            }
            pair {
                FigureCard(name: T("tuup_heart"), value: percent(lowest), unit: "bpm \(T("tuup_lowest"))", series: [], color: Palette.metricRose, onTap: nil)
                if breath {
                    FigureCard(name: T("today_metric_respiratory"), value: model.respiratory.latest.map(oneDecimal), unit: "rpm", series: model.respiratory.series, color: Palette.restColor) { onOpen("respiratory") }
                }
            }
            pair {
                FigureCard(name: T("tuup_efficiency"), value: percent(model.efficiency.latest), unit: "%", series: model.efficiency.series, color: Palette.chargeColor) { onOpen("efficiency") }
                FigureCard(name: T("tuup_restorative"), value: percent(model.restorative.latest), unit: "%", series: model.restorative.series, color: Palette.sleepREM) { onOpen("restorative") }
            }
        }
    }
    private func pair<C: View>(@ViewBuilder _ content: () -> C) -> some View {
        HStack(alignment: .top, spacing: TM.gap, content: content).fixedSize(horizontal: false, vertical: true)
    }
}

private struct FigureCard: View {
    let name: String
    let value: String?
    let unit: String
    let series: [Double]
    let color: Color
    let onTap: (() -> Void)?
    var body: some View {
        TapCard(onTap, fill: true) {
            Note(name)
            HStack(spacing: 0) {
                ValueUnit(value ?? T("tuup_waiting"), value == nil ? "" : unit, 22)
                Spacer(minLength: 4)
                if series.count >= 3 { MiniLine(Array(series.suffix(14)), color).frame(width: 50, height: 24) }
            }.padding(.top, 3)
        }
    }
}

// MARK: - Longer looks, off until someone turns them on

private func trendMark(_ series: [Double], _ least: Double) -> (icon: Trend, color: Color)? {
    guard series.count >= 2 else { return nil }
    let d = series[series.count - 1] - series[series.count - 2]
    return d > least ? (.up, Palette.statusPositive) : d < -least ? (.down, Palette.statusCritical) : nil
}

private struct Column3: View {
    let items: [(String, String)]
    var body: some View {
        HStack(alignment: .top, spacing: 0) {
            ForEach(items, id: \.0) { i in
                VStack(alignment: .leading, spacing: 2) {
                    Caption(i.0, Palette.textTertiary)
                    Text(i.1).nt(NT.bodyNumber.bold()).lineLimit(1)
                }.frame(maxWidth: .infinity, alignment: .leading)
            }
        }
    }
}

struct SleepGoalCard: View {
    let hours: [Double]
    let neededHours: Double
    let debtMin: Double
    var body: some View {
        let slept = hours.last ?? 0
        let need = max(1, neededHours)
        let extra = max(0, need - 7)
        let owed = max(0, debtMin / 60)
        TCard {
            CardHead(T("l10n_sleep_screen_hours_vs_needed_500a0aca")) {
                HStack(spacing: 6) {
                    if let m = trendMark(hours, 0.25) { TrendGlyph(trend: m.icon, color: m.color) }
                    Text("\(whole(slept / need * 100))%").nt(.number(22), Palette.restColor)
                }
            }
            FillBar(min(1, slept / need), Palette.restColor, height: 10).padding(.top, 14)
            WRow {
                Palette.metricPurple.frame(height: 8).weight(7)
                if extra > 0 { Palette.strain066.frame(height: 8).weight(CGFloat(extra)) }
                if owed > 0 { Palette.statusCritical.frame(height: 8).weight(CGFloat(owed)) }
            }.clipShape(Capsule()).padding(.top, 14)
            HStack(spacing: 14) {
                Dotted(Palette.metricPurple, T("ios_sl_healthy"))
                Dotted(Palette.strain066, T("ios_sl_extra"))
                Dotted(Palette.statusCritical, T("ios_sl_debt"))
            }.padding(.top, 10).padding(.bottom, 12)
            RowLine()
            Column3(items: [(T("ios_sl_slept"), "\(oneDecimal(slept)) h"), (T("ios_sl_needed"), "\(oneDecimal(need)) h"),
                            (T("ios_sl_debt"), owed > 0.05 ? spanText(debtMin) : T("ios_sl_none"))]).padding(.top, 12)
        }
    }
}

/// When each of the last nights began and ended, with the usual two times across them.
struct SleepScheduleCard: View {
    let nights: [(start: Int, end: Int)]
    let score: Double?

    private func hour(_ ts: Int) -> Double { SleepView.localClockHour(ts) }
    private func mean(_ v: [Double]) -> Double { v.reduce(0, +) / Double(max(1, v.count)) }
    private func spread(_ v: [Double]) -> Double { let m = mean(v); return mean(v.map { ($0 - m) * ($0 - m) }).squareRoot() }
    private func text(_ h: Double) -> String {
        let m = Int((h * 60).rounded()) + 1_440
        return String(format: "%02d:%02d", m / 60 % 24, m % 60)
    }

    var body: some View {
        // Evenings count back from midnight, so 23:00 and 01:00 sit two hours apart.
        let beds = nights.map { n -> Double in let h = hour(n.start); return h > 12 ? h - 24 : h }
        let wakes = nights.map { hour($0.end) }
        if nights.count >= 3 {
            TCard {
                CardHead(T("l10n_sleep_screen_bedtime_wake_time_b2a22c32")) {
                    if let score { Text("\(whole(score))%").nt(.number(22), Palette.restColor) }
                }
                Note(T("l10n_sleep_screen_sleep_window_over_recent_nights_cc5fd9b8"))
                Canvas { ctx, size in draw(&ctx, size, beds, wakes) }.frame(height: 160).padding(.top, 14).accessibilityHidden(true)
                HStack(spacing: 14) {
                    Dotted(Palette.metricPurple, "\(T("ios_sl_typical_bed")) \(text(mean(beds)))")
                    Dotted(Palette.restColor, "\(T("ios_sl_wake")) \(text(mean(wakes)))")
                }.padding(.vertical, 12)
                RowLine()
                Column3(items: [(T("tuup_score"), score.map { "\(whole($0))%" } ?? "\u{2013}"),
                                (T("ios_sl_variation"), "\(whole((spread(beds) + spread(wakes)) / 2 * 60)) min"),
                                (T("ios_sl_nights"), "\(nights.count)")]).padding(.top, 12)
            }
        }
    }

    private func draw(_ ctx: inout GraphicsContext, _ size: CGSize, _ beds: [Double], _ wakes: [Double]) {
        let left: CGFloat = 40
        let tall = size.height - 18
        func y(_ h: Double) -> CGFloat { min(tall, max(0, tall * CGFloat((h + 4) / 22))) }
        for h in stride(from: -4.0, through: 16.0, by: 4.0) {
            ctx.stroke(straight(CGPoint(x: left, y: y(h)), CGPoint(x: size.width, y: y(h))), with: .color(Palette.hairline), lineWidth: 1)
            label(ctx, size, text(h), .caption, Palette.textTertiary, 0, max(7, y(h)), 0)
        }
        let step = (size.width - left) / CGFloat(nights.count)
        let w = max(4, step * 0.6)
        for i in nights.indices {
            let x = left + step * (CGFloat(i) + 0.5)
            let a = min(y(beds[i]), y(wakes[i])), b = max(y(beds[i]), y(wakes[i]))
            ctx.fill(capsule(x - w / 2, a, w, max(4, b - a), w / 4), with: .color(Palette.restColor.opacity(0.65)))
            if i == 0 || i == nights.count / 2 || i == nights.count - 1 {
                label(ctx, size, dated("EEE", Date(timeIntervalSince1970: TimeInterval(nights[i].end))), .caption, Palette.textTertiary, x, size.height - 7)
            }
        }
        for (h, color) in [(mean(beds), Palette.metricPurple), (mean(wakes), Palette.restColor)] {
            ctx.stroke(straight(CGPoint(x: left, y: y(h)), CGPoint(x: size.width, y: y(h))), with: .color(color.opacity(0.7)), style: StrokeStyle(lineWidth: 1, dash: [6, 4]))
        }
    }
}

// MARK: - A figure's own history

struct SleepFigure: Identifiable { let id: String }

private enum SleepRange: Hashable, CaseIterable {
    case week, month, quarter, half, year, all
    var days: Int? { switch self { case .week: return 7; case .month: return 30; case .quarter: return 90; case .half: return 180; case .year: return 365; case .all: return nil } }
    var name: String { switch self { case .week: return "W"; case .month: return "M"; case .quarter: return "3M"; case .half: return "6M"; case .year: return "1Y"; case .all: return T("ios_sl_all") } }
}

struct SleepFigureSheet: View {
    let key: String
    let days: [DailyMetric]
    let imported: [String: ImportedSleepFigures]
    let napMinutes: [String: Double]
    @State private var range = SleepRange.month

    private var spec: (title: String, unit: String, color: Color) {
        switch key {
        case "efficiency": return (T("tuup_efficiency"), "%", Palette.statusPositive)
        case "consistency": return (T("tuup_regularity"), "%", Palette.metricCyan)
        case "hours_vs_needed": return (T("l10n_sleep_screen_hours_vs_needed_500a0aca"), "%", Palette.restColor)
        case "restorative": return (T("tuup_restorative"), "%", Palette.sleepREM)
        case "respiratory": return (T("today_metric_respiratory"), " rpm", Palette.metricPurple)
        default: return (T("tuup_debt"), " min", Palette.metricRose)
        }
    }
    private func text(_ v: Double) -> String { (key == "respiratory" ? oneDecimal(v) : "\(whole(v))") + spec.unit }

    private var all: [(day: String, value: Double)] {
        if key == "sleep_debt" {
            return SleepDebt.debtSeries(series: days.map { (day: $0.day, totalSleepMin: SleepDebt.creditedSleepMin(mainSleepMin: $0.totalSleepMin, napSleepMin: napMinutes[$0.day] ?? 0)) },
                                        needHours: SleepModel.debtNeedMin(days: days) / 60, importedDebtMin: imported.compactMapValues(\.debtMin))
        }
        let need = SleepModel.sleepNeedMin(days: days)
        return days.enumerated().compactMap { i, d -> (day: String, value: Double)? in
            let v: Double?
            switch key {
            case "efficiency": v = d.efficiency.map { $0 <= 1 ? $0 * 100 : $0 }
            case "consistency":
                let window = days[max(0, i - 13)...i].compactMap { $0.totalSleepMin }.filter { $0 > 0 }
                let m = window.reduce(0, +) / Double(max(1, window.count))
                let sd = (window.map { ($0 - m) * ($0 - m) }.reduce(0, +) / Double(max(1, window.count))).squareRoot()
                v = window.count < 3 ? nil : min(100, max(0, 100 * (1 - sd / 90)))
            case "hours_vs_needed": v = d.totalSleepMin.flatMap { $0 > 0 ? min(100, $0 / need * 100) : nil }
            case "restorative":
                if let deep = d.deepMin, let rem = d.remMin, let total = d.totalSleepMin, total > 0 { v = (deep + rem) / total * 100 } else { v = nil }
            case "respiratory": v = d.respRateBpm
            default: v = nil
            }
            guard let v, v.isFinite else { return nil }
            return (day: d.day, value: v)
        }
    }

    private func within(_ points: [(day: String, value: Double)]) -> [(day: String, value: Double)] {
        guard let count = range.days, let last = points.last?.day else { return points }
        let from = DayKey.shift(last, 1 - count)
        return points.filter { $0.day >= from }
    }

    var body: some View {
        let points = all
        let shown = within(points)
        ScrollView {
            VStack(alignment: .leading, spacing: 16) {
                if points.count < 2 {
                    Text(T("l10n_sleep_screen_not_enough_history_yet_0e2f93b6")).nt(.headline)
                    Text(T("l10n_sleep_screen_this_metric_needs_at_least_two_2de1d37a")).nt(.subhead, Palette.textSecondary)
                } else {
                    HStack(alignment: .center, spacing: 8) {
                        VStack(alignment: .leading, spacing: 2) {
                            Note(T("ios_sl_nights_count", shown.count))
                            Text(spec.title).nt(.title2)
                            if let last = shown.last { Caption(T("l10n_sleep_screen_as_of_latest_first_726f20bb", dayAndMonth(last.day)), Palette.textTertiary) }
                        }.frame(maxWidth: .infinity, alignment: .leading)
                        if let last = shown.last { Text(text(last.value)).nt(.number(26), spec.color) }
                    }
                    TupSegments(SleepRange.allCases, range, label: { $0.name }) { range = $0 }
                    if shown.count < 2 {
                        Text(T("l10n_sleep_screen_not_enough_history_in_this_range_7e2fd640")).nt(.subhead, Palette.textSecondary)
                    } else { chart(shown) }
                }
            }.padding(.horizontal, 24).padding(.top, 28).padding(.bottom, 24)
        }
        .background(Palette.surfaceRaised.ignoresSafeArea())
        .presentationDetents([.medium, .large])
        .presentationDragIndicator(.visible)
    }

    @ViewBuilder private func chart(_ shown: [(day: String, value: Double)]) -> some View {
        let values = shown.map(\.value)
        let low = values.min() ?? 0, high = values.max() ?? 0
        let pad = max(0.5, (high - low) * 0.08)
        TrendChart(points: shown.map { TrendPoint(date: dayDate($0.day), value: $0.value) }, gradient: Gradient(colors: [spec.color, spec.color]),
                   valueRange: (low - pad)...(high + pad), height: 220, valueFormat: { text($0) }, accessibilityLabel: spec.title,
                   yDomain: (low - pad)...(high + pad))
            .id(range)
        RowLine()
        Column3(items: [(T("ios_sl_min"), text(low)), (T("ios_sl_avg"), text(values.reduce(0, +) / Double(values.count))), (T("ios_sl_max"), text(high))])
    }
}

// MARK: - Naps, undo and deleted windows

/// The day's sleep in one bar and the naps under it. A tap opens the nap's own sheet, which edits and removes it.
struct NapsCard<Footer: View>: View {
    let mainMin: Double
    let naps: [CachedSleepSession]
    let onOpen: (CachedSleepSession) -> Void
    @ViewBuilder let footer: () -> Footer
    /// The naps beside the night: the same blue, quieter.
    private let quiet = Palette.restColor.opacity(0.45)

    var body: some View {
        let napMin = naps.reduce(0) { $0 + napAsleepMinutes($1) }
        TCard {
            CardHead(T("tuup_naps_title")) {
                HStack(spacing: 6) {
                    Note(T("tuup_naps_total"))
                    Text(spanText(mainMin + napMin)).nt(.number(17))
                }
            }
            bar(napMin).padding(.top, 12).padding(.bottom, 8)
            HStack(spacing: 8) {
                share(Palette.restColor, T("tuup_naps_night"), mainMin)
                Spacer(minLength: 0)
                share(quiet, T("tuup_naps_title"), napMin)
            }.padding(.bottom, 10)
            RowLine().padding(.bottom, 5)
            ForEach(naps, id: \.startTs) { nap in NapEventRow(nap: nap) { onOpen(nap) } }
            RowLine().padding(.top, 5)
            footer().padding(.bottom, 6 - TM.cardPadding)
        }
    }

    /// The day's sleep as one bar: the night, then the naps.
    private func bar(_ napMin: Double) -> some View {
        Reveal(ms: 900) { t in
            Canvas { ctx, size in
                let gap: CGFloat = 3
                guard mainMin + napMin > 0 else { return }
                let first = (size.width - gap) * CGFloat(mainMin / (mainMin + napMin))
                ctx.fill(capsule(0, 0, first * t, size.height, size.height / 2), with: .color(Palette.restColor))
                ctx.fill(capsule(first + gap, 0, (size.width - first - gap) * t, size.height, size.height / 2), with: .color(quiet))
            }
        }.frame(height: 8).accessibilityHidden(true)
    }

    private func share(_ color: Color, _ name: String, _ minutes: Double) -> some View {
        HStack(spacing: 0) {
            Circle().fill(color).frame(width: 8, height: 8).padding(.trailing, 7)
            Note(name)
            Text(spanText(minutes)).nt(.bodyNumber).padding(.leading, 6)
        }
    }
}

/// A quiet line that opens to say more.
struct OpenLine<Below: View>: View {
    let title: String
    var dot: Color?
    @ViewBuilder let below: () -> Below
    @State private var open = false
    var body: some View {
        VStack(alignment: .leading, spacing: 0) {
            Button { withAnimation(.easeInOut(duration: 0.2)) { open.toggle() } } label: {
                HStack(spacing: 10) {
                    if let dot { Circle().fill(dot).frame(width: 8, height: 8) }
                    Note(title).frame(maxWidth: .infinity, alignment: .leading)
                    TIcon("KeyboardArrowRight", 20, Palette.textTertiary).rotationEffect(.degrees(open ? -90 : 90))
                }.frame(minHeight: 46).contentShape(Rectangle())
            }.buttonStyle(.plain)
            if open { VStack(alignment: .leading, spacing: 10, content: below).padding(.bottom, 10) }
        }
    }
}

/// Why this sleep was the night, what the others count as, and where it was read from.
struct MainSleepFooter: View {
    let source: String
    let reason: String?
    var body: some View {
        OpenLine(title: T("tuup_naps_why")) {
            if let reason { Text(reason).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true) }
            Text(T("tuup_naps_wrong")).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
            Text(source).nt(NT.caption.bold(), Palette.restColor).padding(.horizontal, 8).padding(.vertical, 3).background(Capsule().fill(Palette.restColor.opacity(0.14)))
        }
    }
}

/// The night may be longer than what the strap could tell.
struct ShortNightCard: View {
    var body: some View {
        OpenLine(title: T("tuup_night_short"), dot: Palette.statusWarning) {
            Text(T("l10n_sleep_screen_little_motion_was_recorded_over_f061b7e4")).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true)
        }.padding(.horizontal, TM.cardPadding).background(NoopPanelSurface(cornerRadius: TM.cardRadius))
    }
}

struct SleepUndoCard: View {
    let message: String
    let onUndo: () -> Void
    var body: some View {
        TCard {
            HStack(spacing: 8) {
                Text(message).nt(.footnote, Palette.textSecondary).fixedSize(horizontal: false, vertical: true).frame(maxWidth: .infinity, alignment: .leading)
                Button(action: onUndo) { Text(T("l10n_sleep_screen_undo_39fc7212")).nt(NT.subhead.bold(), Palette.restColor).padding(8).contentShape(Rectangle()) }
                    .buttonStyle(.plain).accessibilityLabel(T("l10n_sleep_screen_undo_sleep_deletion_1774a23c"))
            }
        }
    }
}

/// Nights someone deleted, which the detector leaves alone until they are asked for again.
struct DeletedSleepCard: View {
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var intelligence: IntelligenceEngine
    @AppStorage("sleep.hiddenDeletedWindows") private var hidden = ""
    @State private var busy: Int?
    @State private var said: String?

    private func when(_ ts: Int) -> String { dated("d MMM, HH:mm", Date(timeIntervalSince1970: TimeInterval(ts))) }
    var body: some View {
        let gone = Set(hidden.split(separator: ",").compactMap { Int($0) })
        let windows = repo.dismissedSleepManagementWindows().filter { !gone.contains($0.start) }
        if let said { Text(said).nt(.footnote, Palette.textSecondary) }
        if !windows.isEmpty {
            TCard {
                CardHead(T("l10n_sleep_screen_deleted_sleep_windows_46fea77a"))
                Text(T("l10n_sleep_screen_recompute_a_night_to_clear_its_fd9e15c3")).nt(.footnote, Palette.textSecondary).padding(.vertical, 6)
                ForEach(windows, id: \.start) { w in
                    HStack(spacing: 12) {
                        Text("\(when(w.start)) \u{2013} \(when(w.end))").nt(.footnote, Palette.textSecondary).frame(maxWidth: .infinity, alignment: .leading)
                        word("l10n_sleep_screen_hide_7aee4b04", Palette.textSecondary) {
                            hidden += (hidden.isEmpty ? "" : ",") + "\(w.start)"
                            tell("l10n_sleep_screen_deleted_sleep_window_hidden_5c848a32")
                        }
                        word(busy == w.start ? "l10n_sleep_screen_recomputing_6f8e54e3" : "l10n_sleep_screen_recompute_this_night_5ba0d05c", Palette.restColor) { recompute(w) }
                    }.frame(minHeight: 44)
                }
                Text(T("l10n_sleep_screen_if_this_sleep_came_only_from_d0892088")).nt(.footnote, Palette.textTertiary).padding(.top, 6)
            }
        }
    }
    private func word(_ key: String, _ color: Color, _ act: @escaping () -> Void) -> some View {
        Button(action: act) { Text(T(key)).nt(NT.subhead.bold(), busy == nil ? color : Palette.textTertiary).contentShape(Rectangle()) }.buttonStyle(.plain).disabled(busy != nil)
    }
    private func recompute(_ w: (start: Int, end: Int)) {
        busy = w.start
        Task { @MainActor in
            await repo.allowSleepReDetection(startTs: w.start, endTs: w.end)
            await intelligence.analyzeRecent()
            await repo.refresh()
            busy = nil
            tell("l10n_sleep_screen_sleep_detection_reran_using_the_data_01757aad")
        }
    }
    private func tell(_ key: String) {
        said = T(key)
        Task { @MainActor in
            try? await Task.sleep(nanoseconds: 4_000_000_000)
            said = nil
        }
    }
}

/// A title and a line of explanation, for what the page is waiting on.
struct TupPending: View {
    let title: String
    let text: String
    var body: some View {
        TCard {
            HStack(alignment: .top, spacing: 12) {
                TIcon("AutoGraph", 20, Palette.accent)
                VStack(alignment: .leading, spacing: 6) {
                    Text(title).nt(.headline)
                    Text(text).nt(.subhead, Palette.textSecondary)
                }.fixedSize(horizontal: false, vertical: true)
            }
        }
    }
}
