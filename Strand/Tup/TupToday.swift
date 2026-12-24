import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore

// The pieces of Today and the two score pages opened from it. Every figure arrives resolved from
// LiquidTodayView; nothing here reads the strap or changes a score. Twin of the Android TodayPanels.kt.

/// What the day's heart curve is made of.
struct TupDayHeart {
    var buckets: [HRBucket] = []
    var sleep: (start: Int, end: Int)?
    var workouts: [WorkoutRow] = []
    /// Sleep of the day apart from the night.
    var naps: [CachedSleepSession] = []
    /// False until the day was read, so an unread day is not mistaken for an empty one.
    var loaded = false
}

/// One letter for a weekday, in the app's language.
func dayLetter(_ day: Date) -> String {
    let f = DateFormatter()
    f.locale = AppLanguage.activeLocale
    f.dateFormat = "EEEEE"
    return f.string(from: day).uppercased()
}

func weekEnding(_ day: Date) -> [Date] { (0...6).reversed().compactMap { Calendar.current.date(byAdding: .day, value: -$0, to: day) } }

/// Today, Yesterday, or the short date.
@MainActor func dayName(_ day: Date, today: Date = Repository.logicalDay(Date())) -> String {
    let cal = Calendar.current
    switch cal.dateComponents([.day], from: cal.startOfDay(for: today), to: cal.startOfDay(for: day)).day ?? 0 {
    case 0: return T("today_day_today")
    case -1: return T("today_day_yesterday")
    case 1: return T("tuup_tomorrow")
    default:
        let f = DateFormatter()
        f.locale = AppLanguage.activeLocale
        f.dateFormat = "EEE, d MMM"
        return f.string(from: day).replacingOccurrences(of: ".", with: "")
    }
}

// MARK: - Rules shared with Android's TodayMetricsLogic.kt

enum TupRules {
    private static let nightClosedAfter = 20 * 60
    private static let nightSyncedAfter = 30 * 60
    private static let staleAfter = 60 * 60

    /// Today's night is still incomplete: the strap has not handed over the time after waking up.
    static func nightPartial(isToday: Bool, sleepEnd: Int?, heartTs: [Int], pendingSync: Bool, lastSyncAt: Int?) -> Bool {
        guard isToday, let end = sleepEnd else { return false }
        if let after = heartTs.filter({ $0 > end && $0 <= end + 2 * nightClosedAfter }).max(), after - end >= nightClosedAfter { return false }
        return pendingSync || (lastSyncAt ?? 0) < end + nightSyncedAfter
    }

    /// When today's numbers stop, if that is long enough ago to say so.
    static func staleSince(_ last: Int?, isToday: Bool, now: Int = Int(Date().timeIntervalSince1970)) -> Int? {
        guard let last, isToday, now - last > staleAfter else { return nil }
        return last
    }

    /// Night signals this strap does not give, by vital key: after six nights without a single breathing or skin
    /// reading, "After sleep" would be a promise that is never kept. The first night that brings it puts it back.
    static func neverMeasured(_ days: [DailyMetric]) -> Set<String> {
        let nights = days.filter { ($0.totalSleepMin ?? 0) >= 180 }.suffix(14)
        if nights.count < 6 { return [] }
        var out = Set<String>()
        if nights.allSatisfy({ $0.respRateBpm == nil }) { out.insert("resp") }
        if nights.allSatisfy({ $0.skinTempDevC == nil }) { out.insert("skin") }
        return out
    }

    /// A WHOOP 4.0 has no oxygen reading; the metric stays out unless something brought one.
    static func showsOxygen(_ days: [DailyMetric], estimates: [String: Double]) -> Bool {
        WhoopModel.persisted != .whoop4 || !estimates.isEmpty || days.contains { $0.spo2Pct != nil }
    }

    static func optimalFraction(_ recovery: Double?) -> ClosedRange<Double>? {
        CoupledView.optimalStrainRange(recovery: recovery).map { Double($0.lowerBound) / 21...Double($0.upperBound) / 21 }
    }

    /// The mean of the day's scored stress, or nil while nothing was scored.
    static func stressMean(_ levels: [Double?]) -> Double? {
        let v = levels.compactMap { $0 }
        return v.isEmpty ? nil : (v.reduce(0, +) / Double(v.count) * 10).rounded() / 10
    }

    /// A reading still counts as "now" for two hours.
    static func stressIsNow(_ ts: Int, now: Int = Int(Date().timeIntervalSince1970)) -> Bool { now - ts <= 7_200 }

    /// The night and the day's naps. An import wins the night, but a nap counts whoever recorded it, once. A short
    /// daytime sleep on its own is a nap too: without this, a day whose night is missing would show it as the night.
    static func splitNaps(imported: [CachedSleepSession], computed: [CachedSleepSession], habitual: Int?) -> (sleep: (start: Int, end: Int)?, naps: [CachedSleepSession]) {
        func short(_ s: CachedSleepSession) -> Bool { s.endTs - s.effectiveStartTs < 3 * 3_600 && inDaytime(s.effectiveStartTs) }
        var night = imported.isEmpty ? computed : imported
        if night.allSatisfy(short) { night = computed.allSatisfy(short) ? [] : computed }
        let span = SleepView.mainNightSpan(night, habitualMidsleepSec: habitual)
        var naps: [CachedSleepSession] = []
        // The sleep detector alone takes a quiet hour at a desk for sleep; a short one counts once a person says so.
        for s in (imported + computed.filter { $0.userEdited || !short($0) }).sorted(by: { $0.effectiveStartTs < $1.effectiveStartTs }) {
            if s.endTs - s.effectiveStartTs < 15 * 60 { continue }
            if let span { if s.effectiveStartTs < span.end { continue } } else if !short(s) { continue }
            if !naps.contains(where: { $0.endTs > s.effectiveStartTs }) { naps.append(s) }
        }
        return (span, naps)
    }

    /// True when `start` is a time of day a nap can begin.
    static func inDaytime(_ start: Int) -> Bool {
        (9..<21).contains(Calendar.current.component(.hour, from: Date(timeIntervalSince1970: TimeInterval(start))))
    }
}

func levelColor(_ l: HealthSigns.Level?) -> Color {
    switch l {
    case .normal: return Palette.chargeColor
    case .watch: return Palette.statusWarning
    case .far: return Palette.statusCritical
    case nil: return Palette.textTertiary
    }
}

/// The colour of a 0 to 3 score's band.
func stressColor(_ score: Double) -> Color {
    switch StressBand(score: score) {
    case .low: return StressRamp.calm
    case .medium: return StressRamp.steady
    case .high: return StressRamp.tense
    }
}

func heartAt(_ buckets: [HRBucket], _ at: Int) -> HeartAt? {
    let before = buckets.last { $0.ts <= at }
    let after = buckets.first { $0.ts > at }
    if let before, at - before.ts < heartBucketSeconds { return HeartAt(bpm: before.bpm, estimated: false) }
    guard let before, let after else { return nil }
    let f = Double(at - before.ts) / Double(after.ts - before.ts)
    return HeartAt(bpm: before.bpm + (after.bpm - before.bpm) * f, estimated: true)
}

// MARK: - Header

/// Avatar, the day with its arrows, and the strap's charge. The day opens the calendar.
struct TodayTopBar<Trophy: View>: View {
    let dayTitle: String
    let canGoBack: Bool
    let canGoForward: Bool
    let avatar: Data?
    let onPrevious: () -> Void
    let onNext: () -> Void
    let onPickDay: () -> Void
    let onOpenSettings: () -> Void
    @ViewBuilder let trophy: () -> Trophy

    var body: some View {
        TopBarLayout {
            TupAvatar(data: avatar, action: onOpenSettings)
            HStack(spacing: 0) {
                arrow("KeyboardArrowLeft", T("tuup_previous_day"), canGoBack, onPrevious)
                Button(action: onPickDay) {
                    Text(dayTitle).nt(NT.headline.scaled(1.08)).lineLimit(1).padding(.horizontal, 14).padding(.vertical, 6).contentShape(Rectangle())
                }.buttonStyle(.plain).accessibilityHint(T("today_action_change_day"))
                arrow("KeyboardArrowRight", T("tuup_next_day"), canGoForward, onNext)
            }
            HStack(spacing: 0) {
                trophy()
                StrapStatus()
            }
        }.frame(height: 48)
    }

    private func arrow(_ icon: String, _ label: String, _ on: Bool, _ action: @escaping () -> Void) -> some View {
        Button(action: action) {
            TIcon(icon, 20, Palette.textSecondary).opacity(on ? 1 : 0.3).frame(width: 40, height: 40).contentShape(Circle())
        }.buttonStyle(.plain).disabled(!on).accessibilityLabel(label)
    }
}

/// Start, middle and end. The middle is centred, and gives way to the end when a long date needs it.
private struct TopBarLayout: Layout {
    func sizeThatFits(proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) -> CGSize {
        CGSize(width: proposal.width ?? 320, height: proposal.height ?? 48)
    }
    func placeSubviews(in b: CGRect, proposal: ProposedViewSize, subviews: Subviews, cache: inout ()) {
        guard subviews.count == 3 else { return }
        let start = subviews[0].sizeThatFits(.unspecified)
        let end = subviews[2].sizeThatFits(.unspecified)
        let room = max(0, b.width - start.width - end.width)
        let mid = min(room, subviews[1].sizeThatFits(.unspecified).width)
        subviews[0].place(at: CGPoint(x: b.minX, y: b.midY), anchor: .leading, proposal: .unspecified)
        subviews[2].place(at: CGPoint(x: b.maxX, y: b.midY), anchor: .trailing, proposal: .unspecified)
        let x = min(max((b.width - mid) / 2, start.width), start.width + room - mid)
        subviews[1].place(at: CGPoint(x: b.minX + x, y: b.midY), anchor: .leading, proposal: ProposedViewSize(width: mid, height: b.height))
    }
}

/// Battery while the strap is here; a tap-to-search icon while it is away; the icon turns while data arrives.
/// It alone watches the strap, so a heart-rate tick never redraws the page.
private struct StrapStatus: View {
    @EnvironmentObject private var live: LiveState
    @EnvironmentObject private var model: AppModel
    @EnvironmentObject private var router: NavRouter

    private var pct: Double? {
        #if DEBUG
        if CommandLine.arguments.contains("--demo-seed") { return 82 }
        #endif
        if case .charge(let percent, _, _) = LiquidTodayView.StrapBatteryDisplay.resolve(
            activeIsWhoop: live.activeIsWhoop, connected: live.connected, batteryPct: live.batteryPct, charging: live.charging,
            ringPct: live.ouraBatteryPct, ringCharging: live.ouraWearState == .charging) { return percent }
        return nil
    }
    private var here: Bool {
        #if DEBUG
        if CommandLine.arguments.contains("--demo-seed") { return true }
        #endif
        return live.connected
    }

    var body: some View {
        let tint = !here ? Palette.textSecondary : (pct.map { $0 < 20 } ?? false) ? Palette.statusCritical : Palette.textPrimary
        Button {
            if here { router.openDevices() } else { model.scan() }
        } label: {
            HStack(spacing: 7) {
                if !here || live.backfilling {
                    Pulse(ms: 1_400, on: live.backfilling) { p in TIcon("TupSync", 18, tint).rotationEffect(.degrees(360 * p)) }
                } else { TIcon("TupStrap", 18, tint) }
                if here, let pct { Text("\(Int(pct.rounded()))%").nt(.number(15.5)).lineLimit(1) }
            }.padding(.horizontal, 4).frame(minHeight: 40).contentShape(Rectangle())
        }.buttonStyle(.plain).accessibilityLabel(T(here ? "nav_devices" : "tuup_find_strap"))
    }
}

// MARK: - The three scores

struct ScoreArc {
    let label: String
    let value: String?
    let fraction: Double
    let color: Color
    let empty: String
    var target: ClosedRange<Double>?
    var faded = false
    /// One word under the number, while it is still being learned.
    var note: String?
    let onTap: () -> Void
}

/// Sleep, Recovery and Effort side by side, Recovery larger.
struct ThreeArcs: View {
    let sleep: ScoreArc
    let recovery: ScoreArc
    let effort: ScoreArc
    var body: some View {
        HStack(alignment: .bottom, spacing: 0) {
            SmallArc(a: sleep, size: 96, stroke: 9, number: 27)
            Spacer(minLength: 0)
            SmallArc(a: recovery, size: 142, stroke: 12, number: 42)
            Spacer(minLength: 0)
            SmallArc(a: effort, size: 96, stroke: 9, number: 27)
        }.padding(.top, 4).padding(.bottom, 6)
    }
}

private struct SmallArc: View {
    let a: ScoreArc
    let size: CGFloat
    let stroke: CGFloat
    let number: CGFloat
    var body: some View {
        Button(action: a.onTap) {
            // The opening at the foot of the arc is empty, so the name moves up into it.
            VStack(spacing: 0) {
                ArcGauge(a.fraction, a.color, stroke: stroke, target: a.target) {
                    VStack(spacing: 0) {
                        if let value = a.value {
                            if let n = Int(value) { CountUp(Double(n), .number(number)) } else { Text(value).nt(.number(number)).lineLimit(1) }
                            if let note = a.note { Text(note).nt(.caption, Palette.textSecondary).lineLimit(1) }
                        } else {
                            if let note = a.note { Text(note).nt(NT.caption.bold()).lineLimit(1).fixedSize() }
                            Text(a.empty).nt(.caption, Palette.textSecondary).multilineTextAlignment(.center).lineLimit(a.empty.contains(" ") ? 2 : 1).minimumScaleFactor(0.7).frame(width: size * 0.62)
                        }
                    }
                }.frame(width: size, height: size).opacity(a.faded ? 0.7 : 1)
                Text(a.label).nt(NT.subhead.bold(), a.color).lineLimit(1).fixedSize().offset(y: -size * 0.075)
            }.frame(width: size).contentShape(Rectangle())
        }.buttonStyle(TupPress()).accessibilityElement(children: .ignore)
            .accessibilityLabel("\(a.label), \(a.value ?? a.empty)").accessibilityAddTraits(.isButton)
    }
}

// MARK: - Health and stress

struct HealthStressRow: View {
    let signs: [HealthSigns.Reading]
    let stress: Double?
    let curve: [StressPoint]
    let isToday: Bool
    let onOpenHealth: () -> Void
    let onOpenStress: () -> Void

    var body: some View {
        HStack(spacing: TM.gap) { health; tension }.fixedSize(horizontal: false, vertical: true)
    }

    @ViewBuilder private var health: some View {
        let judged = signs.filter { $0.level != nil }
        let ok = judged.filter { $0.level == .normal }.count
        let allOk = !judged.isEmpty && ok == judged.count
        DuoCard(icon: "HealthAndSafetyOutline", title: T("nav_health"), onTap: onOpenHealth) {
            if signs.isEmpty {
                isToday ? DuoWait(T("tuup_after_sleep"), T("tuup_health_waiting", HealthSigns.Sign.allCases.count))
                    : DuoWait(T("tuup_no_reading").upperFirst, T("tuup_day_no_night"))
            } else if judged.isEmpty {
                DuoWait(T("tuup_hs_learn_x", min(signs.map(\.nights).max() ?? 0, Baselines.minNightsTrust - 1), Baselines.minNightsTrust), T("tuup_hs_learn"))
            } else {
                DuoValue(value: T("tuup_x_of_y", ok, judged.count), word: T(allOk ? "tuup_normal" : "tuup_attention"),
                         tint: allOk ? Palette.chargeColor : Palette.statusWarning) { EmptyView() }
                HStack(spacing: 4) {
                    ForEach(judged, id: \.sign) { RoundedRectangle(cornerRadius: 3).fill(levelColor($0.level)).frame(height: 6) }
                }.frame(height: 22)
            }
        }
    }

    @ViewBuilder private var tension: some View {
        DuoCard(icon: "GraphicEqOutline", title: T("nav_stress"), onTap: isToday ? onOpenStress : nil) {
            if let stress {
                let band = StressBand(score: stress)
                DuoValue(value: oneDecimal(stress), word: T(band == .low ? "tuup_low" : band == .medium ? "tuup_medium" : "tuup_high"),
                         tint: band == .low ? Palette.chargeColor : band == .medium ? Palette.statusWarning : Palette.effortColor) {
                    if isToday, let last = curve.last(where: { $0.level != nil }) { StressLatest(ts: Int(last.ts), level: last.level ?? 0) }
                }
                let bars = Array(StressTrace.bridged(curve).suffix(24))
                Reveal { t in
                    HStack(alignment: .bottom, spacing: 2) {
                        if bars.isEmpty {
                            ForEach(0..<16, id: \.self) { _ in RoundedRectangle(cornerRadius: 2).fill(Palette.surfaceInset).frame(height: 3) }
                        } else {
                            ForEach(bars, id: \.ts) { b in
                                RoundedRectangle(cornerRadius: 2).fill(b.estimated ? Palette.metricCyan.opacity(0.55) : stressColor(b.level))
                                    .frame(height: max(3, 22 * CGFloat(b.level / 3) * t))
                            }
                        }
                    }.frame(height: 22, alignment: .bottom)
                }.accessibilityHidden(true)
            } else {
                isToday ? DuoWait(T("tuup_waiting"), T("tuup_stress_waiting")) : DuoWait(T("tuup_no_reading").upperFirst, T("tuup_day_no_heart"))
            }
        }
    }
}

/// The latest reading, small beside the day's mean. One that is no longer recent also says its hour, and where
/// there is no room the hour goes first and then the reading, never the mean.
private struct StressLatest: View {
    let ts: Int
    let level: Double
    private var reading: some View {
        HStack(spacing: 4) {
            Circle().fill(stressColor(level)).frame(width: 6, height: 6)
            Text(oneDecimal(level)).nt(.caption, Palette.textSecondary).lineLimit(1)
        }.fixedSize()
    }
    var body: some View {
        let recent = TupRules.stressIsNow(ts)
        ViewThatFits(in: .horizontal) {
            if !recent {
                HStack(spacing: 5) {
                    reading
                    Text("\(Calendar.current.component(.hour, from: Date(timeIntervalSince1970: TimeInterval(ts))))h").nt(.caption, Palette.textTertiary).lineLimit(1).fixedSize()
                }
            }
            reading
            Color.clear.frame(width: 0, height: 1)
        }.padding(.leading, 9).accessibilityElement(children: .ignore)
            .accessibilityLabel((recent ? T("tuup_st_now") : T("tuup_st_last", clockOf(ts))) + " " + oneDecimal(level))
    }
}

private struct DuoCard<Content: View>: View {
    let icon: String
    let title: String
    let onTap: (() -> Void)?
    @ViewBuilder let content: () -> Content
    var body: some View {
        TapCard(onTap, fill: true) {
            CardHead(title, icon, Palette.textPrimary) { if onTap != nil { Chevron() } }.padding(.bottom, 8)
            content()
        }
    }
}

private struct DuoValue<Beside: View>: View {
    let value: String
    let word: String
    let tint: Color
    @ViewBuilder let beside: () -> Beside
    var body: some View {
        HStack(spacing: 0) {
            Text(value).nt(.number(22)).lineLimit(1).fixedSize()
            HStack(spacing: 0) { beside(); Spacer(minLength: 0) }.frame(maxWidth: .infinity)
            Text(word).nt(.subhead, tint).lineLimit(1).fixedSize()
        }.padding(.bottom, 6)
    }
}

/// What a card says before its first number: when it comes, and what brings it.
private struct DuoWait: View {
    let title: String
    let why: String
    init(_ title: String, _ why: String) { self.title = title; self.why = why }
    var body: some View {
        VStack(alignment: .leading, spacing: 3) {
            Text(title).nt(.headline).lineLimit(1)
            Text(why).nt(.caption, Palette.textSecondary).lineLimit(2).fixedSize(horizontal: false, vertical: true)
        }
    }
}

// MARK: - The day

/// A day with nothing recorded says so and offers the way back.
struct EmptyDayCard: View {
    let onToday: () -> Void
    var body: some View {
        TCard {
            VStack(spacing: 0) {
                TIcon("TupStrap", 28, Palette.textTertiary)
                Text(T("tuup_empty_day")).nt(.headline).multilineTextAlignment(.center).padding(.top, 12)
                Text(T("tuup_empty_day_why")).nt(.subhead, Palette.textSecondary).multilineTextAlignment(.center).padding(.top, 4)
                Button(action: onToday) {
                    Text(T("tuup_back_today")).nt(.headline, Palette.surfaceBase).padding(.horizontal, 22).padding(.vertical, 11)
                        .background(Capsule().fill(Palette.chargeColor))
                }.buttonStyle(TupPress()).padding(.top, 16)
            }.frame(maxWidth: .infinity).padding(.vertical, 14)
        }
    }
}

struct MyDayCard: View {
    let heart: TupDayHeart
    let asleepMin: Double?
    let dayStart: Int
    let isToday: Bool
    let effortScale: EffortScale
    let onOpenSleep: () -> Void
    let onOpenWorkout: (WorkoutRow) -> Void
    @State private var picked: Int?
    @State private var openNap: OpenNap?
    @ObservedObject private var edits = DayEdits.shared

    var body: some View {
        let now = Int(Date().timeIntervalSince1970)
        let doubt = edits.doubt(on: dayStart)
        let workouts = heart.workouts.filter { $0.endTs >= dayStart && $0.startTs < dayStart + 86_400 }.sorted { $0.startTs < $1.startTs }
        let nights = (heart.sleep.map { [DayBlock(start: $0.start, end: $0.end, color: Palette.restColor)] } ?? [])
            + heart.naps.map { DayBlock(start: $0.effectiveStartTs, end: $0.endTs, color: Palette.restColor) }
        TCard {
            CardHead(T("tuup_my_day")) {
                HStack(spacing: 0) {
                    if let picked { MomentReading(at: picked, heart: heart, workouts: workouts) } else if isToday { Note(clockOf(now)) }
                }.frame(height: 26)   // the reading is taller than the clock; the card must not jump
            }
            DayLine(dayStart: dayStart, blocks: nights + workouts.map { DayBlock(start: $0.startTs, end: $0.endTs, color: Palette.effortColor) },
                    now: isToday ? now : nil, picked: picked,
                    under: Self.heartBlocks(heart.buckets.map(\.ts).filter { $0 >= dayStart })).padding(.top, 10)
            DayHours().padding(.top, 2)
            if heart.sleep != nil || !workouts.isEmpty || !heart.naps.isEmpty || doubt != nil { Color.clear.frame(height: 10) }
            if let s = heart.sleep {
                let awake = awakeMinutes(s.start, s.end, asleepMin).map { T("tuup_awake_min", spanShort($0)) }
                EventRow(icon: "BedtimeOutline", value: spanText(asleepMin ?? Double(s.end - s.start) / 60), color: Palette.restColor,
                         name: T("nav_sleep"), detail: "\(clockOf(s.start)) \u{2013} \(clockOf(s.end))", under: awake, onTap: onOpenSleep)
            }
            // In the order they happened, whatever they are.
            ForEach(Array(Set(workouts.map(\.startTs) + heart.naps.map(\.effectiveStartTs))).sorted(), id: \.self) { at in
                ForEach(Array(workouts.filter { $0.startTs == at }.enumerated()), id: \.offset) { _, w in
                    WorkoutEventRow(w: w, scale: effortScale) { onOpenWorkout(w) }
                }
                ForEach(Array(heart.naps.filter { $0.effectiveStartTs == at }.enumerated()), id: \.offset) { _, n in NapEventRow(nap: n) { openNap = OpenNap(nap: n) } }
            }
            if let doubt { NapQuestion(nap: doubt) { edits.answer(doubt, $0) } }
        }
        .modifier(DayScrub(at: $picked, dayStart: dayStart, until: isToday ? now : dayStart + 86_399, inset: TM.cardPadding))
        .sheet(item: $openNap) { NapSheet(nap: $0.nap) }
    }

    /// The part of the day with heart rate, and in the estimate's blue the silences joined between readings.
    static func heartBlocks(_ times: [Int]) -> [DayBlock] {
        let measured = Palette.textPrimary.opacity(0.26), estimated = Palette.metricCyan.opacity(0.38)
        var out: [DayBlock] = []
        for (i, from) in times.enumerated() {
            let to = from + heartBucketSeconds
            if let last = out.last {
                if hasHeartGap([times[i - 1], from]) {
                    out.append(DayBlock(start: last.end, end: from, color: estimated))
                    out.append(DayBlock(start: from, end: to, color: measured))
                } else { out[out.count - 1].end = to }
            } else { out.append(DayBlock(start: from, end: to, color: measured)) }
        }
        return out
    }
}

/// What was going on at the moment under the finger: the time, the heart, and sleep or a workout by color.
private struct MomentReading: View {
    let at: Int
    let heart: TupDayHeart
    let workouts: [WorkoutRow]
    var body: some View {
        let asleep = heart.sleep.map { ($0.start...max($0.start, $0.end)).contains(at) } ?? false
        let napping = heart.naps.contains { at >= $0.effectiveStartTs && at <= $0.endTs }
        let training = workouts.first { at >= $0.startTs && at <= $0.endTs }
        HStack(spacing: 0) {
            if let training { TIcon(tupSportIcon(training.sport), 16, Palette.effortColor).padding(.trailing, 8) }
            else if napping || asleep { TIcon(napping ? "TupNap" : "BedtimeOutline", 16, Palette.restColor).padding(.trailing, 8) }
            Note(clockOf(at)).padding(.trailing, 10)
            if let bpm = heartAt(heart.buckets, at) {
                TIcon("Favorite", 14, bpm.estimated ? Palette.metricCyan : Palette.metricRose).padding(.trailing, 5)
                ValueUnit((bpm.estimated ? "\u{2248}" : "") + "\(Int(bpm.bpm.rounded()))", "bpm")
            } else { Note(T("tuup_no_reading"), Palette.textTertiary) }
        }.fixedSize()
    }
}

struct WorkoutEventRow: View {
    let w: WorkoutRow
    let scale: EffortScale
    let onTap: () -> Void
    var body: some View {
        let km = w.distanceM.flatMap { $0 >= 100 ? " \u{b7} \(oneDecimal($0 / 1000)) km" : nil } ?? ""
        EventRow(icon: tupSportIcon(w.sport), value: w.strain.map { UnitFormatter.effortDisplay($0, scale: scale) } ?? "\u{2013}", color: Palette.effortColor,
                 name: WorkoutSource.displaySport(w.sport), detail: "\(clockOf(w.startTs)) \u{b7} \(minutesOf(w)) min\(km)", onTap: onTap)
    }
}

struct NapEventRow: View {
    let nap: CachedSleepSession
    let onTap: () -> Void
    var body: some View {
        let minutes = Int(napAsleepMinutes(nap).rounded())
        let awake = awakeMinutes(nap.effectiveStartTs, nap.endTs, Double(minutes)).map { T("tuup_awake_min", spanShort($0)) }
        EventRow(icon: "TupNap", value: minutes < 60 ? "\(minutes)m" : spanText(Double(minutes)), color: Palette.restColor,
                 name: T("tuup_ed_nap"), detail: "\(clockOf(nap.effectiveStartTs)) \u{2013} \(clockOf(nap.endTs))", under: awake, onTap: onTap)
    }
}

/// Heart through the day with its low, mean and high. A tap opens the full chart.
struct HeartCard: View {
    let heart: TupDayHeart
    let dayStart: Int
    let isToday: Bool
    let title: String
    var showMax = false
    let onTap: () -> Void
    @State private var picked: Int?

    var body: some View {
        let rows = heart.buckets.filter { $0.ts >= dayStart }
        let now = Int(Date().timeIntervalSince1970)
        TapCard(onTap) {
            CardHead(title, "Favorite", Palette.metricRose) {
                HStack(spacing: 0) {
                    if let picked { MomentReading(at: picked, heart: heart, workouts: []) }
                    else if showMax { if let top = rows.map(\.maxBpm).max() { ValueUnit("\(Int(top.rounded()))", T("tuup_max")) } }
                    else if let last = rows.last { ValueUnit("\(Int(last.bpm.rounded()))", "bpm", 21) }
                }.frame(height: 26)
            }
            Group {
                if rows.count < 2 {
                    Note(T(isToday ? "tuup_heart_waiting" : "tuup_no_reading")).frame(maxWidth: .infinity).frame(height: 76)
                } else {
                    DayHeartChart(points: rows.map { ($0.ts, $0.bpm) }, dayStart: dayStart, color: Palette.metricRose, live: isToday,
                                  picked: picked.map { ($0, heartAt(rows, $0)) })
                        .modifier(DayScrub(at: $picked, dayStart: dayStart, until: isToday ? now : dayStart + 86_399, taps: false))
                }
            }.padding(.top, 12)
            DayHours().padding(.top, 7)
            if hasHeartGap(rows.map(\.ts)) { Legend(T("tuup_estimate"), Palette.metricCyan, start: 0).padding(.top, 8) }
            if !showMax && rows.count >= 2 {
                RowLine().padding(.top, 12)
                HStack(spacing: 0) {
                    stat(T("tuup_min"), rows.map(\.minBpm).min() ?? 0)
                    Spacer(minLength: 0)
                    stat(T("tuup_avg"), rows.map(\.bpm).reduce(0, +) / Double(rows.count))
                    Spacer(minLength: 0)
                    stat(T("tuup_max"), rows.map(\.maxBpm).max() ?? 0)
                }.padding(.top, 11)
            }
        }
    }

    private func stat(_ name: String, _ v: Double) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: 0) {
            Text("\(name) ").nt(.subhead, Palette.textSecondary)
            Text("\(Int(v.rounded()))").nt(.number(15.5))
        }
    }
}

// MARK: - The week

struct WeekCard: View {
    let days: [DailyMetric]
    let restByDay: [String: Double]
    let effortToday: Double?
    let selectedDay: Date
    var body: some View {
        let byDay = Dictionary(days.suffix(400).map { ($0.day, $0) }, uniquingKeysWith: { _, b in b })
        TCard {
            CardHead(T("tuup_week")) {
                HStack(spacing: 0) {
                    Legend(T("today_metric_charge"), Palette.chargeColor)
                    Legend(T("today_metric_effort"), Palette.effortColor)
                    Legend(T("today_metric_rest"), Palette.restColor)
                }
            }
            WeekTriples(days: weekEnding(selectedDay).map { d in
                let key = Repository.localDayKey(d)
                let today = key == Repository.localDayKey(selectedDay)
                return WeekTriple(label: dayLetter(d), parts: [
                    (byDay[key]?.recovery, Palette.chargeColor),
                    (today ? effortToday ?? byDay[key]?.strain : byDay[key]?.strain, Palette.effortColor),
                    (restByDay[key], Palette.restColor),
                ], today: today)
            }).padding(.top, 16)
        }
    }
}

// MARK: - The panel

/// One line of the panel, resolved by the caller.
struct PanelItem: Identifiable {
    let metric: KeyMetric
    let value: String
    let unit: String
    let series: [Double]
    var caption: String?
    let onTap: (() -> Void)?
    var id: String { metric.rawValue }

    var icon: String {
        switch metric {
        case .charge: return "BatteryChargingFullOutline"
        case .effort: return "BoltOutline"
        case .rest: return "BedtimeOutline"
        case .hrv: return "TupPulse"
        case .restingHr: return "Favorite"
        case .bloodOxygen: return "TupDrop"
        case .respiratory: return "TupBreath"
        case .steps: return "TupSteps"
        case .weight: return "MonitorWeightOutline"
        case .calories: return "TupFlame"
        case .skinTemp: return "TupThermo"
        }
    }

    /// Short names, so the number beside them never has to shrink.
    var name: String {
        switch metric {
        case .hrv: return T("tuup_hrv")
        case .restingHr: return T("tuup_resting")
        case .bloodOxygen: return T("tuup_oxygen")
        case .skinTemp: return T("tuup_skin")
        case .charge: return T("today_metric_charge")
        case .effort: return T("today_metric_effort")
        case .rest: return T("today_metric_rest")
        case .respiratory: return T("today_metric_respiratory")
        case .steps: return T("today_metric_steps")
        case .weight: return T("today_metric_weight")
        case .calories: return T("today_metric_calories")
        }
    }

    var trend: Trend? { metric == .skinTemp ? nil : trendOf(series, tolerance: metric == .bloodOxygen ? 0.01 : 0.03) }

    /// Green when the move is a good one, amber when it is not, grey when it says nothing either way.
    var color: Color {
        let goodUp: Bool?
        switch metric {
        case .charge, .rest, .hrv, .steps, .calories, .effort: goodUp = true
        case .restingHr: goodUp = false
        default: goodUp = nil
        }
        guard let trend, trend != .flat, let goodUp else { return Palette.textSecondary }
        return (trend == .up) == goodUp ? Palette.chargeColor : Palette.statusWarning
    }
}

struct PanelCard: View {
    let items: [PanelItem]
    let windowDays: Int
    let onEdit: () -> Void
    var body: some View {
        TCard {
            CardHead(T("tuup_panel")) {
                Note(T("tuup_versus_days", windowDays))
                Button(action: onEdit) {
                    TIcon("TuneOutline", 17, Palette.textSecondary).frame(width: 32, height: 32, alignment: .trailing).contentShape(Rectangle())
                }.buttonStyle(.plain).padding(.leading, 6).accessibilityLabel(T("l10n_today_screen_edit_key_metrics_f95e61a4"))
            }
            ForEach(Array(items.enumerated()), id: \.element.id) { i, it in
                if i > 0 { RowLine() }
                PanelRow(icon: it.icon, name: it.name, value: it.value, unit: it.unit, series: it.series, trend: it.trend, color: it.color,
                         caption: it.caption, onTap: it.onTap)
            }
        }
    }
}

// MARK: - Score pages

/// The page a score opens, over Today.
struct ScorePage<Content: View>: View {
    let title: String
    let day: Date
    let onInfo: () -> Void
    @ViewBuilder let content: () -> Content
    var body: some View {
        TupPage(title: title) {
            HStack(spacing: 0) {
                Note(dayName(day))
                Button(action: onInfo) { TIcon("InfoOutline", 19, Palette.textSecondary).frame(width: 36, height: 36, alignment: .trailing).contentShape(Rectangle()) }
                    .buttonStyle(.plain).accessibilityLabel(T("apple_more_info"))
            }
        } content: { content() }
    }
}

struct BigGauge: View {
    let value: String?
    let fraction: Double
    let color: Color
    let line: String
    var target: ClosedRange<Double>?
    var body: some View {
        ArcGauge(fraction, color, stroke: 17, ticks: true, target: target) {
            VStack(spacing: 0) {
                if let value, let n = Int(value) { CountUp(Double(n), .number(54)) } else { Text(value ?? "\u{2013}").nt(.number(54)) }
                Text(line).nt(NT.subhead.bold(), color).lineLimit(2).multilineTextAlignment(.center).frame(width: 170)
            }
        }.frame(width: 252, height: 252).frame(maxWidth: .infinity).frame(height: 224, alignment: .top)
    }
}

/// One vital against the last thirty days: the pale band is the usual spread, the dot is this night.
private struct UsualRow: Identifiable {
    let icon: String
    let name: String
    let value: String
    let unit: String
    let series: [Double]
    let higherIsBetter: Bool?
    let key: String
    var id: String { key }
}

private struct UsualRowView: View {
    let r: UsualRow
    let onTap: () -> Void
    var body: some View {
        let past = r.series.dropLast()
        let mean = past.isEmpty ? 0 : past.reduce(0, +) / Double(past.count)
        let sd = past.count < 4 ? 0 : (past.reduce(0) { $0 + ($1 - mean) * ($1 - mean) } / Double(past.count)).squareRoot()
        let z = sd > 0 ? min(3, max(-3, ((r.series.last ?? mean) - mean) / sd)) : 0
        let trend: Trend? = past.count < 4 ? nil : z > 0.35 ? .up : z < -0.35 ? .down : .flat
        let color: Color = {
            guard let trend, trend != .flat, let good = r.higherIsBetter else { return Palette.textSecondary }
            return (trend == .up) == good ? Palette.chargeColor : Palette.statusWarning
        }()
        Button(action: onTap) {
            HStack(spacing: 0) {
                TIcon(r.icon, 17, Palette.textSecondary).padding(.trailing, 11)
                Text(r.name).nt(.body).lineLimit(1).frame(maxWidth: .infinity, alignment: .leading)
                if past.count >= 4 { RangeBar(at: CGFloat(0.5 + z / 6), color: color).frame(width: 82) }
                ValueUnit(r.value, r.unit).frame(width: 92, alignment: .trailing)
                TrendGlyph(trend: trend, color: color).padding(.leading, 10)
            }.frame(height: 50).contentShape(Rectangle())
        }.buttonStyle(.plain)
    }
}

struct RecoveryPage<More: View>: View {
    let day: Date
    let score: Double?
    let empty: String
    let row: DailyMetric?
    let days: [DailyMetric]
    let restByDay: [String: Double]
    let why: ScoreReasons.Recovery?
    /// Nights measured so far while the usual is still being learned, else nil.
    let learning: Int?
    let onOpenMetric: (String) -> Void
    let onInfo: () -> Void
    @ViewBuilder let more: () -> More

    private var past: [DailyMetric] {
        let from = Repository.localDayKey(Calendar.current.date(byAdding: .day, value: -29, to: day) ?? day)
        let to = row?.day ?? Repository.localDayKey(day)
        return days.filter { $0.day >= from && $0.day <= to }
    }

    private func rows(_ past: [DailyMetric]) -> [UsualRow] {
        guard let row else { return [] }
        var out: [UsualRow] = []
        if let v = row.avgHrv {
            out.append(UsualRow(icon: "MonitorHeartOutline", name: T("tuup_hrv"), value: "\(Int(v.rounded()))", unit: "ms", series: past.compactMap(\.avgHrv), higherIsBetter: true, key: "hrv"))
        }
        if let v = row.restingHr {
            out.append(UsualRow(icon: "Favorite", name: T("tuup_resting"), value: "\(v)", unit: "bpm", series: past.compactMap { $0.restingHr.map(Double.init) }, higherIsBetter: false, key: "rhr"))
        }
        if let v = row.respRateBpm {
            out.append(UsualRow(icon: "TupBreath", name: T("today_metric_respiratory"), value: oneDecimal(v), unit: "rpm", series: past.compactMap(\.respRateBpm), higherIsBetter: nil, key: "resp"))
        }
        if let v = restByDay[row.day] {
            out.append(UsualRow(icon: "BedtimeOutline", name: T("nav_sleep"), value: "\(Int(v.rounded()))", unit: "%", series: past.compactMap { restByDay[$0.day] }, higherIsBetter: true, key: "rest"))
        }
        if let v = row.skinTempDevC, !VitalBands.isAbsoluteSkinTemp(v) {
            out.append(UsualRow(icon: "TupThermo", name: T("tuup_skin"), value: signedDecimal(v), unit: "\u{b0}C",
                                series: past.compactMap { $0.skinTempDevC.flatMap { VitalBands.isAbsoluteSkinTemp($0) ? nil : $0 } }, higherIsBetter: nil, key: "skin"))
        }
        return out
    }

    var body: some View {
        let past = past
        let rows = rows(past)
        let hrv = past.compactMap(\.avgHrv)
        ScorePage(title: T("today_metric_charge"), day: day, onInfo: onInfo) {
            BigGauge(value: score.map { "\(Int($0.rounded()))" }, fraction: (score ?? 0) / 100, color: score.map { Palette.recoveryColor($0) } ?? Palette.textSecondary,
                     line: score.map { T($0 >= 67 ? "tuup_ready" : $0 >= 34 ? "tuup_steady" : "tuup_rest_today") } ?? empty)
            if let learning, score == nil { LearningCard(nights: learning) }
            // The reasons already carry every row's figure and its points; without them the rows stand alone.
            if let why {
                let never = TupRules.neverMeasured(days)
                RecoveryWhyCard(why: why, hidden: Set((never.contains("resp") ? [.breath] : []) + (never.contains("skin") ? [.skin] : [])), onOpenMetric: onOpenMetric)
            } else if !rows.isEmpty {
                TCard {
                    if learning != nil && score == nil { CardHead(T("tuup_wy_tonight")) }
                    ForEach(Array(rows.enumerated()), id: \.element.id) { i, r in
                        if i > 0 { RowLine() }
                        UsualRowView(r: r) { onOpenMetric(r.key) }
                    }
                }
            }
            ScoreWeek(day: day, pick: { d in days.last { $0.day == d }?.recovery }, text: { "\(Int($0.rounded()))" }, color: { Palette.recoveryColor($0) }, max: 100) { onOpenMetric("recovery") }
            if hrv.count >= 4 {
                TapCard({ onOpenMetric("hrv") }) {
                    CardHead(T("tuup_hrv"), "MonitorHeartOutline") { ValueUnit("\(Int((hrv.last ?? 0).rounded()))", "ms", 21) }
                    MiniLine(Array(hrv.suffix(14)), Palette.chargeColor).frame(height: 56).padding(.top, 12)
                    HStack(spacing: 0) {
                        Note(T("tuup_days_ago", min(hrv.count, 14)))
                        Spacer(minLength: 0)
                        Note(T("today_day_today"))
                    }.padding(.top, 6)
                }
            }
            if why == nil { more() }
        }
    }
}

struct ScoreWeek: View {
    let day: Date
    let pick: (String) -> Double?
    let text: (Double) -> String
    let color: (Double) -> Color
    let max: Double?
    let onTap: (() -> Void)?
    var body: some View {
        let week = weekEnding(day)
        let values = week.map { pick(Repository.localDayKey($0)) }
        let known = values.compactMap { $0 }
        TapCard(onTap) {
            CardHead(T("tuup_week")) { if !known.isEmpty { Note(T("tuup_average_value", text(known.reduce(0, +) / Double(known.count)))) } }
            WeekColumns(bars: week.enumerated().map { i, d in
                WeekBar(label: dayLetter(d), value: values[i], text: values[i].map(text), color: color(values[i] ?? 0), today: i == 6)
            }, max: max).padding(.top, 14)
        }
    }
}

struct EffortPage: View {
    let day: Date
    let effort: Double?
    let recovery: Double?
    let scale: EffortScale
    let heart: TupDayHeart
    let dayStart: Int
    let isToday: Bool
    let days: [DailyMetric]
    let onOpenWorkout: (WorkoutRow) -> Void
    let onOpenHeart: () -> Void
    let onOpenMetric: (String) -> Void
    let onInfo: () -> Void
    @EnvironmentObject private var repo: Repository
    @EnvironmentObject private var profile: ProfileStore
    @State private var zones: [Double]?
    // The split goes with the workouts it was made for, so a list that changes meanwhile never mislabels it.
    @State private var why: (load: ScoreReasons.Load, of: [WorkoutRow])?

    private func number(_ v: Double) -> String { scale == .whoop ? oneDecimal(v) : "\(Int(v.rounded()))" }
    private var workouts: [WorkoutRow] {
        heart.workouts.filter { $0.endTs >= dayStart && $0.startTs < dayStart + 86_400 }.sorted { $0.startTs > $1.startTs }
    }

    private func line(_ shown: Double?, _ goal: Double?, _ outOf: Double) -> String {
        guard let shown else { return T(isToday ? "tuup_waiting" : "tuup_no_reading") }
        guard let goal, isToday else { return T("tuup_out_of", Int(outOf)) }
        return shown < goal ? T("tuup_to_target", number(goal - shown)) : T("tuup_target_met")
    }

    var body: some View {
        let outOf = scale == .whoop ? 21.0 : 100.0
        let shown = effort.map { UnitFormatter.effortValue($0, scale: scale) }
        let target = TupRules.optimalFraction(recovery)
        ScorePage(title: T("today_metric_effort"), day: day, onInfo: onInfo) {
            BigGauge(value: shown.map(number), fraction: (shown ?? 0) / outOf, color: Palette.effortColor,
                     line: line(shown, target.map { $0.lowerBound * outOf }, outOf), target: target)
            if let shown, let why {
                EffortWhyCard(load: why.load, workouts: why.of, shown: shown, unit: scale == .whoop ? 0.1 : 1, number: number, onOpenWorkout: onOpenWorkout)
            }
            HeartCard(heart: heart, dayStart: dayStart, isToday: isToday, title: T("tuup_heart_day"), showMax: true, onTap: onOpenHeart)
            if why == nil, let zones, zones.contains(where: { $0 > 0 }) {
                TCard {
                    CardHead(T("tuup_zones")) { Note(zoneClock(zones.reduce(0, +))) }
                    ZoneBars(minutes: zones).padding(.top, 14)
                }
            }
            if why == nil && !workouts.isEmpty {
                TCard { ForEach(Array(workouts.enumerated()), id: \.offset) { _, w in WorkoutEventRow(w: w, scale: scale) { onOpenWorkout(w) } } }
            }
            ScoreWeek(day: day, pick: { d in
                (d == Repository.localDayKey(day) ? effort : days.last { $0.day == d }?.strain).map { UnitFormatter.effortValue($0, scale: scale) }
            }, text: number, color: { _ in Palette.effortColor }, max: nil) { onOpenMetric("strain") }
        }
        .task(id: "\(heart.buckets.count)-\(effort ?? -1)-\(workouts.count)") { await split() }
    }

    private func split() async {
        let samples = await repo.hrSamples(from: dayStart, to: dayStart + 86_399, limit: 200_000)
        let key = Repository.localDayKey(day)
        let resting = days.last { $0.day == key }?.restingHr.map(Double.init) ?? StrainScorer.defaultRestingHR
        let list = workouts
        let spans = list.map { ScoreReasons.Span(start: $0.startTs, end: $0.endTs) }
        let (maxHR, sex, method, set, shown, from) = (profile.effortHRmax, profile.sex, PuffinExperiment.effortMethod, profile.hrZoneSet, effort, dayStart)
        let (minutes, load) = await Task.detached(priority: .userInitiated) { () -> ([Double], ScoreReasons.Load?) in
            let load = shown.flatMap {
                ScoreReasons.effort(shown: $0, hr: samples, dayStart: from, maxHR: maxHR, restingHR: resting, method: method, sex: sex, spans: spans, zones: set)
            }
            return (HRZones.timeInZone(samples, zoneSet: set).seconds.map { $0 / 60 }, load)
        }.value
        zones = minutes
        why = load.map { ($0, list) }
    }
}
