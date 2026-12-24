#if os(iOS)
import StrandAnalytics
import StrandDesign
import SwiftUI
import WhoopStore
import WidgetKit

/// Reads the store the way the screens do, with the same rules, so a widget and its screen agree.
/// Twin of Android's `WidgetFeed`.
@MainActor enum TupWidgetFeed {
    private static var readAt = Date.distantPast
    private static var next: Task<Void, Never>?

    /// One read at most every `every` seconds, and always one after the last call, so the newest data is never
    /// the one that is skipped. Does nothing without a widget on the Home Screen.
    static func publish(from model: AppModel, every: TimeInterval = 60) async {
        guard next == nil, WidgetTelemetry.widgetsInstalled else { return }
        let wait = every - Date().timeIntervalSince(readAt)
        guard wait > 0 else {
            await refresh(model)
            return
        }
        next = Task {
            try? await Task.sleep(for: .seconds(wait))
            next = nil
            await refresh(model)
        }
    }

    static func refresh(_ model: AppModel) async {
        readAt = Date()
        if await read(model).save() { WidgetCenter.shared.reloadAllTimelines() }
    }

    static func read(_ model: AppModel) async -> TupWidgetDay {
        let repo = model.repo, profile = model.profile
        let now = Int(Date().timeIntervalSince1970)
        let today = Repository.logicalDayKey(Date())
        let start = dayStartSec(today)
        let days = repo.days
        let row = repo.today ?? days.last { $0.day == today }
        let scale = UnitPrefs.resolveEffortScale(UserDefaults.standard.string(forKey: UnitPrefs.effortScaleKey) ?? "")
        func shown(_ strain: Double?) -> Double? { strain.map { UnitFormatter.effortValue($0, scale: scale) } }

        var out = TupWidgetDay(day: today)
        out.language = Bundle.main.preferredLocalizations.first
        out.look = UserDefaults.standard.string(forKey: AppearanceMode.storageKey)

        // Recovery, or how many nights it still needs.
        let learning = RecoveryScorer.calibrationNights(baselines: repo.chargeBaselines, hasRecovery: row?.recovery != nil)
        let prior = TodayView.lastScoredRecoveryDay(days: days, selectedDayKey: row?.day ?? today, isToday: true, todayScored: row?.recovery != nil, isCalibrating: learning != nil)
        let charge = LiquidTodayView.ChargeDisplay.resolve(todayRecovery: row?.recovery, priorScored: prior, calibrationNights: learning, todayKey: row?.day ?? today)
        out.recovery = charge.pct.map(whole)
        out.carried = charge.pct != nil && row?.recovery == nil
        if case .calibrating(let n) = charge { out.nights = n }
        out.nightsNeeded = Baselines.minNightsRecovery

        let restRows = await repo.exploreSeries(key: "sleep_performance", source: "my-whoop")
        let rest = Dictionary(restRows.map { ($0.day, $0.value) }, uniquingKeysWith: { _, b in b })
        out.sleep = TodayView.freshRestScore(todayValue: rest[row?.day ?? today], lastDay: restRows.last?.day, lastValue: restRows.last?.value, isTodaySelected: true, todayKey: today).map(whole)

        let buckets = await repo.hrBuckets(from: start, to: now, bucketSeconds: 300)
        let sessions = await repo.allSleepSessions(days: 14)
        if let night = DayMetrics.mainAndNaps(sessions, dayStart: start, dayEnd: dayStartSec(DayKey.shift(today, 1))).main {
            out.bed = night.effectiveStartTs
            out.wake = night.endTs
            let kinds = ["wake": 0, "rem": 1, "light": 2, "deep": 3]
            out.stages = AnalyticsEngine.decodeStages(night.stagesJSON).compactMap { s in
                let a = max(s.start, night.effectiveStartTs), b = min(s.end, night.endTs)
                guard let kind = kinds[s.stage], b > a else { return nil }
                return TupWidgetDay.Stage(start: a, end: b, kind: kind)
            }
        }
        out.asleepMin = row?.totalSleepMin.flatMap { $0 > 0 ? whole($0) : nil }
        let need = await repo.exploreSeries(key: "sleep_need_min", source: "my-whoop").last { $0.day == row?.day ?? today }?.value ?? 0
        out.needMin = whole(need > 0 ? need : SleepModel.debtNeedMin(days: days))

        let beats = await repo.hrSamples(from: start, to: now, limit: 200_000)
        let (most, least, method, sex) = (profile.effortHRmax, row?.restingHr.map(Double.init) ?? StrainScorer.defaultRestingHR, PuffinExperiment.effortMethod, profile.sex)
        let live = await Task.detached(priority: .utility) {
            StrainScorer.strain(beats, maxHR: most, restingHR: least, method: method, sex: sex, bridgeGaps: true)
        }.value
        let effort = StrainScorer.effectiveEffort(live: live, stored: row?.strain)
        out.effort = shown(effort)
        out.effortMax = scale == .whoop ? 21 : 100
        out.effortGoal = CoupledView.optimalStrainRange(recovery: row?.recovery).map { scale == .whoop ? Double($0.lowerBound) : Double($0.lowerBound) / 21 * 100 }

        out.heart = buckets.map { TupWidgetDay.Point(sec: $0.ts, value: tenth($0.bpm)) }
        out.heartNow = buckets.last.map { whole($0.bpm) }
        out.heartAt = buckets.last?.ts ?? 0
        out.heartMin = buckets.map(\.minBpm).min().map { whole(Double($0)) }
        out.heartMax = buckets.map(\.maxBpm).max().map { whole(Double($0)) }

        let curve = await StressDayCurve.today(repo: repo, personalBaseline: PuffinExperiment.stressPersonalBaselineEnabled)?.result.timeline ?? []
        let points = curve.map { StressPoint(ts: Int64($0.startTs), level: $0.level, moving: $0.maskedForActivity) }
        out.stressCurve = points.compactMap { p in p.level.map { TupWidgetDay.Point(sec: Int(p.ts), value: $0) } }
        out.stressEstimate = StressTrace.bridged(points).filter(\.estimated).map { TupWidgetDay.Point(sec: Int($0.ts), value: $0.level) }
        out.stress = TupRules.stressMean(points.map(\.level))
        if out.stress == nil {
            let stored = await repo.series(key: "stress", source: "my-whoop")
            out.stress = await Task.detached(priority: .utility) { StressModel(days: days, stored: stored)?.score }.value
        }

        let minutes = await repo.hrBuckets(from: dayStartSec(DayKey.shift(today, -7)), to: now, bucketSeconds: 60)
        let top = profile.hrZoneSet.maxHR
        let energy = await Task.detached(priority: .utility) {
            TrendsMath.energyWeek(today: today, now: now, days: days, rest: rest, sessions: sessions, heart: minutes, maxHr: top).last?.value
        }.value
        out.energy = energy.map { whole($0.now) }
        out.energyWake = energy?.wake.map(whole)
        out.energyCurve = energy?.curve.map { TupWidgetDay.Point(sec: $0.ts, value: tenth($0.v)) } ?? []

        var steps = Dictionary(await repo.resolvedSeries(key: "steps_est", source: "my-whoop").values.map { ($0.day, $0.value) }, uniquingKeysWith: { _, b in b })
        for d in days { if let n = d.steps, n > 0 { steps[d.day] = Double(n) } }
        out.steps = steps[today].map(whole)

        let charges = await batteries(repo, now)
        out.battery = (model.live.connected ? model.live.batteryPct : nil).map(whole) ?? charges.last.map { min(100, max(0, whole($0.soc))) }
        out.batteryDays = BatteryEstimator.estimate(samples: charges, ratedHours: BatteryEstimator.ratedLifeHoursWhoop4).map { whole($0.remainingHours / 24) }
        out.lastSeen = max(charges.last?.ts ?? 0, buckets.last?.ts ?? 0)

        if let job = await repo.workoutRows(days: 2).filter({ $0.startTs >= start }).max(by: { $0.endTs < $1.endTs }) {
            out.workout = TupWidgetDay.Workout(start: job.startTs, end: job.endTs, name: WorkoutSource.displaySport(job.sport), effort: shown(job.strain))
        }
        let byDay = Dictionary(days.map { ($0.day, $0) }, uniquingKeysWith: { _, b in b })
        out.week = weekEnding(today).map { key in
            let d = key == today ? row : byDay[key]
            return TupWidgetDay.Bar(day: key, recovery: d?.recovery.map(whole), effort: shown(key == today ? effort : d?.strain),
                                    asleepMin: d?.totalSleepMin.flatMap { $0 > 0 ? whole($0) : nil }, steps: steps[key].map(whole))
        }
        return out
    }

    private static func batteries(_ repo: Repository, _ now: Int) async -> [(ts: Int, soc: Double)] {
        let kept = (try? await repo.storeHandle()?.batterySamples(deviceId: repo.deviceId, from: now - 14 * 86_400, to: now, limit: 2_000)) ?? []
        return kept.compactMap { s in s.soc.map { (ts: s.ts, soc: $0) } }.sorted { $0.ts < $1.ts }
    }

    private static func whole(_ v: Double) -> Int { Int(v.rounded()) }
    private static func tenth(_ v: Double) -> Double { (v * 10).rounded() / 10 }
}

/// The widget that was tapped, until its screen has opened.
@MainActor final class WidgetTap: ObservableObject {
    static let shared = WidgetTap()
    @Published var open: TupWidgetKind?
}

#if DEBUG
/// The widgets with a made-up day, as large as an iPhone shows them. For the screenshots only.
struct WidgetsDemo: View {
    let page: Int
    private var day: TupWidgetDay {
        let today = TupWidgetDay.today()
        let start = Int(Calendar.current.startOfDay(for: TupWidgetDay.date(today)).timeIntervalSince1970)
        let now = start + 15 * 3_600 + 2_040
        var d = TupWidgetDay(day: today)
        d.recovery = 78; d.sleep = 82; d.effort = 11.4; d.effortGoal = 14; d.asleepMin = 424; d.needMin = 470
        d.bed = start - 1_200; d.wake = start + 25_500
        let nights: [(Int, Int)] = [(2, 20), (3, 50), (2, 40), (1, 20), (2, 45), (3, 30), (0, 6), (2, 50), (1, 34), (2, 46), (0, 4), (1, 40), (2, 40)]
        var at = start - 1_200
        for (kind, minutes) in nights {
            d.stages.append(.init(start: at, end: at + minutes * 60, kind: kind))
            at += minutes * 60
        }
        d.heart = stride(from: start, to: now, by: 300).filter { !(start + 45_000..<start + 47_400).contains($0) }.map { t in
            let h = Double(t - start) / 3_600
            return .init(sec: t, value: 54 + 14 * max(0, sin((h - 6) / 5)) + 95 * exp(-pow((h - 9.2) / 0.35, 2)) + 4 * sin(h * 9))
        }
        d.heartNow = 72; d.heartAt = now; d.heartMin = 49; d.heartMax = 162
        d.stress = 1.2
        d.stressCurve = stride(from: start + 16_200, to: now, by: 1_800).filter { !(start + 36_000..<start + 41_000).contains($0) }.map { t in
            .init(sec: t, value: 1.3 + 1.1 * sin(Double(t - start) / 4_300))
        }
        d.stressEstimate = [.init(sec: start + 36_000, value: 1.1), .init(sec: start + 37_800, value: 1.2), .init(sec: start + 39_600, value: 1.3)]
        d.energy = 58; d.energyWake = 84
        d.energyCurve = stride(from: start + 25_500, to: now, by: 900).map { t in .init(sec: t, value: 84 - 26 * Double(t - start - 25_500) / Double(now - start - 25_500)) }
        d.steps = 6_240; d.battery = 64; d.batteryDays = 3; d.lastSeen = Int(Date().timeIntervalSince1970)
        d.workout = .init(start: start + 32_000, end: start + 34_880, name: WorkoutSource.displaySport("Running"), effort: 8.2)
        let week: [(Int, Double, Int)] = [(61, 9.8, 8_100), (48, 14.2, 10_500), (72, 7.1, 5_300), (55, 12.6, 9_000), (30, 16.3, 7_400), (66, 5.4, 11_800), (78, 11.4, 6_240)]
        d.week = week.enumerated().map { i, v in .init(day: TupWidgetDay.shift(today, i - 6), recovery: v.0, effort: v.1, asleepMin: 420, steps: v.2) }
        d.language = Bundle.main.preferredLocalizations.first
        d.look = UserDefaults.standard.string(forKey: AppearanceMode.storageKey)
        return d
    }

    private func shot(_ kind: TupWidgetKind, _ w: CGFloat, _ h: CGFloat, empty: Bool = false) -> some View {
        var d = day
        if empty { d = TupWidgetDay(day: d.day); d.nights = 5; d.language = day.language }
        let now = Date(timeIntervalSince1970: TimeInterval(day.heartAt))
        let painter = TupWidgetPainter(look: d.look, language: d.language, phoneIsDark: true, now: now)
        return Image(uiImage: painter.draw(kind, d, CGSize(width: w, height: h))).clipShape(RoundedRectangle(cornerRadius: 24))
    }

    var body: some View {
        let kinds = TupWidgetKind.allCases
        ScrollView {
            VStack(spacing: 8) {
                switch page {
                case 0:
                    LazyVGrid(columns: [GridItem(.fixed(158)), GridItem(.fixed(158))], spacing: 8) {
                        ForEach(kinds.filter { $0 != .day }, id: \.self) { shot($0, 158, 158) }
                    }.scaleEffect(0.95, anchor: .top)
                case 1: ForEach(kinds, id: \.self) { shot($0, 338, 158).scaleEffect(0.42).frame(width: 170, height: 66) }
                default:
                    LazyVGrid(columns: [GridItem(.fixed(180)), GridItem(.fixed(180))], spacing: 8) {
                        ForEach([TupWidgetKind.today, .week, .sleep, .strap, .recovery, .steps], id: \.self) { shot($0, 338, 354).scaleEffect(0.52).frame(width: 178, height: 186) }
                        shot(.recovery, 158, 158, empty: true)
                        shot(.sleep, 158, 158, empty: true)
                    }
                }
            }.padding(.top, 60).frame(maxWidth: .infinity)
        }.background(Color(white: 0.45)).ignoresSafeArea()
    }
}
#endif
#endif
