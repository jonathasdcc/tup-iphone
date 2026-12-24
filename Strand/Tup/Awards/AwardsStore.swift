import Foundation
import StrandAnalytics
import TupTrain
import WhoopStore

/// Gathers the days for `Awards` and keeps what was earned. An award is written down on the day it was reached and
/// never taken back, even if a later calculation would no longer give it.
@MainActor final class AwardsStore: ObservableObject {
    static let shared = AwardsStore()
    private static let source = "tuup-award"
    private static let all = "0000-00-00"
    private static let end = "9999-99-99"

    /// A day this old no longer changes, so its minutes are not looked at again.
    private static let settledDays = 7
    /// Reading a day's stress takes a moment, so an old history is worked through a few days at a time.
    private static let stressAtOnce = 8
    private static let stressHalfHours = 16
    private static let calmShare = 0.85
    /// Nights the usual is learned from, with room for gaps.
    private static let usualWindow = 120

    @Published private(set) var items: [AwardItem]?
    private var running: Task<Void, Never>?

    /// Calls that arrive meanwhile wait for the one under way.
    func refresh(_ repo: Repository, _ profile: ProfileStore) async {
        if let running { return await running.value }
        let task = Task {
            // Nothing is lost when the store cannot be read: the page keeps the last reading.
            guard await repo.storeHandle() != nil else { return }
            let facts = await facts(repo, profile)
            let progress = await Task.detached(priority: .utility) { Awards.all(facts) }.value
            guard let kept = await kept(repo) else { return }
            var now = AwardsRead.withKept(progress, kept)
            await keep(repo, now.filter { $0.earned && kept[$0.award] == nil })
            // What was looked at while this was being worked out stays looked at.
            for i in now.indices {
                if let seen = items?.first(where: { $0.award == now[i].award && $0.earned })?.seen { now[i].seen = max(now[i].seen, seen) }
            }
            if items != now { items = now }
        }
        running = task
        await task.value
        running = nil
    }

    func mark(_ repo: Repository, _ awards: [AwardItem], _ seen: AwardSeen) async {
        let moved = awards.filter { $0.earned && $0.seen < seen }.map { i in var c = i; c.seen = seen; return c }
        guard !moved.isEmpty else { return }
        items = items?.map { i in moved.first { $0.award == i.award } ?? i }
        await keep(repo, moved)
    }

    private func keep(_ repo: Repository, _ items: [AwardItem]) async {
        guard !items.isEmpty else { return }
        let rows = items.compactMap { i in i.on.map { MetricPoint(day: $0.key, key: i.award.key, value: Double(i.seen.rawValue)) } }
        _ = try? await repo.storeHandle()?.upsertMetricSeries(rows, deviceId: Self.source)
    }

    /// Nil when the store could not be read, so an earned award is never taken for a new one.
    private func kept(_ repo: Repository) async -> [Awards.Award: (on: TrainDay, seen: AwardSeen)]? {
        guard let db = await repo.storeHandle(), let keys = try? await db.metricKeys(deviceId: Self.source) else { return nil }
        var out: [Awards.Award: (on: TrainDay, seen: AwardSeen)] = [:]
        for a in Awards.Award.allCases where keys.contains(a.key) {
            guard let rows = try? await db.metricSeries(deviceId: Self.source, key: a.key, from: Self.all, to: Self.end) else { return nil }
            guard let first = rows.min(by: { $0.day < $1.day }), let day = TrainDay(first.day) else { continue }
            out[a] = (day, AwardSeen(rawValue: Int(first.value)) ?? .visited)
        }
        return out
    }

    // MARK: - The days

    private func series(_ repo: Repository, _ key: String) async -> [String: Double] {
        Dictionary(await repo.resolvedSeries(key: key, source: "my-whoop").values.map { ($0.day, $0.value) }, uniquingKeysWith: { _, b in b })
    }

    private func saved(_ repo: Repository, _ key: String) async -> [String: Double] {
        let rows = (try? await repo.storeHandle()?.metricSeries(deviceId: TrendsStore.source, key: key, from: Self.all, to: Self.end)) ?? []
        return Dictionary(rows.map { ($0.day, $0.value) }, uniquingKeysWith: { _, b in b })
    }

    private func facts(_ repo: Repository, _ profile: ProfileStore) async -> Awards.Facts {
        let today = Repository.logicalDayKey(Date())
        let start = await BeforeTheApp.start(repo)
        let merged = repo.days.filter { $0.day <= today && start?.hides($0.day) != true }
        let own = repo.vitalRows.filter { $0.source == .noopComputed && $0.metric.day <= today && start?.hides($0.metric.day) != true }.map(\.metric)
        let need = await series(repo, "sleep_need_min")
        let estimated = await series(repo, "steps_est")
        let sessions = await repo.allSleepSessions()
        let journal = await repo.journalEntries()
        var main: [String: CachedSleepSession] = [:]
        for s in sessions where s.endTs - s.effectiveStartTs >= 3 * 3_600 {
            let day = Repository.localDayKey(Date(timeIntervalSince1970: TimeInterval(s.endTs)))
            if let old = main[day], old.endTs - old.effectiveStartTs >= s.endTs - s.effectiveStartTs { continue }
            main[day] = s
        }
        let minutes = await minutes(repo, profile, own.map(\.day).sorted(), main, sessions, today)

        let hub = TrainHub.shared.store
        await hub.load()
        if hub.catalog == nil { hub.gatherExercises() }
        let gym = AwardsRead.gym(hub.data.workouts, hub.catalog)
        let first = own.map(\.day).min()
        let from = first.map(dayStartSec)
        // Other workouts only matter by their hour. What the app only guessed at is not one.
        let others = from == nil ? [] : await repo.workoutRows().filter { $0.startTs >= (from ?? 0) && $0.sport != "detected" }.map { w in
            Awards.Workout(day: TrainDay(ts: w.startTs), hour: Calendar.current.component(.hour, from: Date(timeIntervalSince1970: TimeInterval(w.startTs))), gym: false)
        }

        let ownNights = own.filter { $0.restingHr != nil }.map(\.day).sorted()
        var younger: [TrainDay: Double] = [:]
        if ownNights.count >= TrendsMath.bodyAgeNights {
            let settled = ownNights[TrendsMath.bodyAgeNights - 1]
            for (day, body) in await saved(repo, TrendsStore.bodyAgeKey) where day >= settled && day <= today {
                if let d = TrainDay(day) { younger[d] = Double(profile.age) - body }
            }
        }
        let newYears = await newYears(repo, first, today)
        let (height, window, strong, early, calm) = (profile.heightCm, Self.usualWindow, minutes.strong, minutes.early, minutes.calm)

        let days = await Task.detached(priority: .utility) { () -> [Awards.Day] in
            let ownBy = Dictionary(own.map { ($0.day, $0) }, uniquingKeysWith: { _, b in b })
            let mergedBy = Dictionary(merged.map { ($0.day, $0) }, uniquingKeysWith: { _, b in b })
            let ownDays = Set(ownBy.keys)
            // Each night against the ones before it, the way the Health page does.
            let nights = mergedBy.merging(ownBy) { _, b in b }.values.sorted { $0.day < $1.day }
            var signs: [String: [HealthSigns.Sign: HealthSigns.Reading]] = [:]
            for (i, row) in nights.enumerated() where ownDays.contains(row.day) {
                let before = Array(nights[max(0, i - window)..<i])
                for sign in HealthSigns.Sign.allCases { signs[row.day, default: [:]][sign] = HealthSigns.on(sign, row: row, days: before, own: ownDays) }
            }
            var answers: [String: [Int: Bool]] = [:]
            for e in journal {
                if let at = MorningCheck.questions.firstIndex(of: e.question) { answers[e.day, default: [:]][at] = e.answeredYes }
            }
            let all = Set(mergedBy.keys).union(ownDays).union(answers.keys.filter { $0 <= today }).sorted()
            return all.compactMap { key in
                guard let date = TrainDay(key) else { return nil }
                let m = mergedBy[key], o = ownBy[key], read = signs[key] ?? [:]
                var d = Awards.Day(date)
                d.ownNight = (o?.totalSleepMin ?? 0) > 0
                d.worn = d.ownNight || o?.strain != nil
                d.recovery = m?.recovery
                d.sleepMin = m?.totalSleepMin
                d.needMin = m?.sleepNeedMin ?? need[key].flatMap { $0 > 0 ? $0 : nil } ?? 480
                d.deepMin = m?.deepMin
                if let s = main[key] {
                    // Counted from noon, so going to bed after midnight is later, not earlier.
                    let t = Calendar.current.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: TimeInterval(s.effectiveStartTs)))
                    d.bedMin = ((t.hour ?? 0) * 60 + (t.minute ?? 0) + 720) % 1_440
                }
                d.resting = o?.restingHr.map(Double.init)
                d.restingUsual = read[.resting]?.usual
                d.hrv = o?.avgHrv
                d.hrvUsual = read[.hrv]?.usual
                d.signsNormal = read.count == HealthSigns.Sign.allCases.count && read.values.allSatisfy { $0.level == .normal }
                d.calmestEarly = early[key] == 1
                d.steps = o?.steps.flatMap { $0 > 0 ? $0 : nil } ?? estimated[key].map { Int($0) }
                d.effort = m?.strain.map { UnitFormatter.effortValue($0, scale: .whoop) }
                d.aim = CoupledView.optimalStrainRange(recovery: m?.recovery).map { Double($0.lowerBound)...Double($0.upperBound) }
                d.strong = strong[key]
                d.answers = answers[key] ?? [:]
                d.calm = calm[key] == 1
                return d
            }
        }.value
        return Awards.Facts(today: TrainDay(today) ?? .today, days: days, workouts: gym + others, heightCm: height, newYears: newYears, yearsYounger: younger)
    }

    /// The strap on a quarter of an hour before midnight and a quarter of an hour after it.
    private func newYears(_ repo: Repository, _ first: String?, _ today: String) async -> Set<TrainDay> {
        guard let first = first.flatMap({ TrainDay($0) })?.parts.year, let last = TrainDay(today)?.parts.year, first < last else { return [] }
        var out: Set<TrainDay> = []
        for year in (first + 1)...last {
            let day = TrainDay(year, 1, 1)
            let midnight = dayStartSec(day.key)
            let heart = await repo.hrBuckets(from: midnight - 900, to: midnight + 900, bucketSeconds: 60)
            if heart.contains(where: { $0.ts < midnight }) && heart.contains(where: { $0.ts >= midnight }) { out.insert(day) }
        }
        return out
    }

    private struct Minutes { var strong: [String: Int] = [:]; var early: [String: Double] = [:]; var calm: [String: Double] = [:] }

    /// What needs the strap's own minutes. Each day is worked out once and kept.
    private func minutes(_ repo: Repository, _ profile: ProfileStore, _ days: [String], _ main: [String: CachedSleepSession], _ sessions: [CachedSleepSession], _ today: String) async -> Minutes {
        let zones = profile.hrZoneSet
        let asleep = sessions.filter { $0.endTs >= $0.effectiveStartTs }.map { $0.effectiveStartTs...$0.endTs }
        let strongMark = await saved(repo, "strong_mark")
        let moderate = await saved(repo, "strong_moderate")
        let vigorous = await saved(repo, "strong_vigorous")
        let earlyMark = await saved(repo, "low_mark")
        let calmMark = await saved(repo, "calm_mark")
        var out = Minutes()
        out.early = await saved(repo, "low_early")
        out.calm = await saved(repo, "calm_day")
        var stressLeft = Self.stressAtOnce
        let oldest = DayKey.shift(today, -Self.settledDays)

        func write(_ day: String, _ rows: [(String, Double)]) async {
            _ = try? await repo.storeHandle()?.upsertMetricSeries(rows.map { MetricPoint(day: day, key: $0.0, value: $0.1) }, deviceId: TrendsStore.source)
        }

        for key in days.reversed() {
            let from = dayStartSec(key)
            let end = min(dayStartSec(DayKey.shift(key, 1)), Int(Date().timeIntervalSince1970))
            guard end > from else { continue }
            let settled = key < oldest

            var s: DayMetrics.Strong?
            if settled && strongMark[key] != nil {
                if let m = moderate[key], m >= 0 { s = DayMetrics.Strong(Int(m), Int(vigorous[key] ?? 0)) }
            } else if key == today {
                let heart = await repo.hrBuckets(from: from, to: end, bucketSeconds: 60)
                s = heart.isEmpty ? nil : DayMetrics.strong(heart, zones: zones)
            } else {
                s = await TrendsStore.shared.pastStrong(repo, key, from, end, zones)
            }
            if let s { out.strong[key] = s.points }

            if let night = main[key], !(settled && earlyMark[key] != nil) {
                let a = night.effectiveStartTs - 16 * 3_600
                let print = await repo.hrFingerprintUnion(from: a, to: night.endTs)
                let mark = TrendsMath.mark("\(print)|\(night.effectiveStartTs)|\(night.endTs)")
                if earlyMark[key] != mark {
                    let heart = await repo.hrBuckets(from: a, to: night.endTs, bucketSeconds: 60)
                    let low = DayMetrics.night(heart, start: night.effectiveStartTs, end: night.endTs, asleep: asleep, zones: zones)?.lowSec
                    let early: Double = low.map { $0 < (night.effectiveStartTs + night.endTs) / 2 ? 1 : 0 } ?? -1
                    out.early[key] = early
                    await write(key, [("low_early", early), ("low_mark", mark)])
                }
            }

            if key == today || (settled && calmMark[key] != nil) || stressLeft == 0 { continue }
            let mark = TrendsMath.mark(await repo.hrFingerprintUnion(from: from, to: end - 1))
            if calmMark[key] == mark { continue }
            stressLeft -= 1
            let at = Date(timeIntervalSince1970: TimeInterval(end - 1))
            guard let curve = await StressDayCurve.today(repo: repo, now: at, personalBaseline: PuffinExperiment.stressPersonalBaselineEnabled) else { continue }
            let levels = curve.result.timeline.compactMap(\.level)
            let calm: Double = levels.count >= Self.stressHalfHours && Double(levels.filter { $0 < 1 }.count) >= Double(levels.count) * Self.calmShare ? 1 : 0
            out.calm[key] = calm
            await write(key, [("calm_day", calm), ("calm_mark", mark)])
        }
        return out
    }
}
