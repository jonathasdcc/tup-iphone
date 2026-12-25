import Foundation
import StrandAnalytics
import WhoopProtocol
import WhoopStore

// What the Trends tab and its pages show, worked out once and kept. Twin of the Android file TrendsData.kt: it reads the
// store, hands the maths to StrandAnalytics and keeps the result, so opening a page from the tab shows it at once.

/// The six figures Trends compares, with what counts as a change worth mentioning.
enum Figure: String, CaseIterable, Hashable {
    case recovery, sleep, hrv, resting, steps, regularity

    var rule: TrendCompare.Rule {
        switch self {
        case .recovery: return TrendCompare.Rule(true, 2)
        case .sleep: return TrendCompare.Rule(true, 10)
        case .hrv: return TrendCompare.Rule(true, 2)
        case .resting: return TrendCompare.Rule(false, 1)
        case .steps: return TrendCompare.Rule(true, 500)
        case .regularity: return TrendCompare.Rule(true, 3)
        }
    }
}

enum TrendsPeriod: Hashable { case week, month }

/// One figure over the chosen period: its mean, the change against the period before, and what is usual.
struct FigureRead {
    let figure: Figure
    let now: Double?
    let change: TrendCompare.Change?
    let usual: TrendCompare.Usual?
}

struct TrendsRead {
    let figures: [FigureRead]
    private func of(_ v: TrendCompare.Verdict) -> [FigureRead] {
        figures.filter { $0.change?.verdict == v }.sorted { ($0.change?.weight ?? 0) > ($1.change?.weight ?? 0) }
    }
    var better: [FigureRead] { of(.better) }
    var same: [FigureRead] { of(.same) }
    var worse: [FigureRead] { of(.worse) }
    var compared: Int { figures.filter { $0.change != nil }.count }
}

private func mean(_ v: [Double]) -> Double? { v.isEmpty ? nil : v.reduce(0, +) / Double(v.count) }

/// The six personal bests.
enum RecordKind: CaseIterable, Hashable {
    case sleep, recovery, resting, hrv, steps, effort
    var higher: Bool { self != .resting }
}

struct PersonalRecord { let kind: RecordKind; let best: TrendCompare.Best; let thisMonth: Bool }

enum AutoHabit: String { case moreSleep, earlyBed, moreSteps, hardDay }

/// Something this person does, and how many Recovery points go with it. `name` is a journal question when `auto` is nil.
struct Helper { let auto: AutoHabit?; let name: String; let delta: Double }

struct NightPoint { let day: String; let dropPct: Double; let lowMinute: Int }

struct BodyAgeRead {
    let result: BodyAge.Result
    let inputs: VitalityEngine.Inputs
    let strong: Double?
    let strength: Double?
    let history: [(month: String, age: Double)]
    let nights: Int
    /// Nights so far while the month holds too few of them, else nil.
    var settling: Int? {
        #if DEBUG
        if let i = CommandLine.arguments.firstIndex(of: "--demo-nights"), i + 1 < CommandLine.arguments.count { return Int(CommandLine.arguments[i + 1]) }
        #endif
        return nights < TrendsMath.bodyAgeNights ? nights : nil
    }
}

/// What needs the strap's own minutes and takes a moment to read.
struct TrendsMinutes {
    /// The last 28 days, oldest first; nil where the strap has no heart rate.
    let strong: [(day: String, value: DayMetrics.Strong?)]
    /// Minutes in heart zones 1 to 5 over the same days.
    let zones: [(day: String, value: [Int]?)]
    let zoneSet: HRZoneSet
    let still: DayMetrics.Still?
    let stillWeek: [(day: String, value: Int?)]
    let night: DayMetrics.Night?
    let nights: [(day: String, value: NightPoint?)]
    let energy: [(day: String, value: DayEnergy.Day?)]
    let bodyAge: BodyAgeRead?

    func strongWeek(_ back: Int) -> [DayMetrics.Strong?] { strong.dropLast(7 * back).suffix(7).map(\.value) }
    var energyToday: DayEnergy.Day? { energy.last?.value }

    /// Zone minutes added up over `count` days ending `back` days ago; nil without any heart rate.
    func zoneSum(_ count: Int, back: Int = 0) -> [Int]? {
        let days = zones.dropLast(back).suffix(count).compactMap(\.value)
        return days.isEmpty ? nil : (0..<5).map { z in days.reduce(0) { $0 + $1[z] } }
    }

    /// The seven days before these, once enough of them are known to compare with.
    var zonesBefore: [Int]? { zones.dropLast(7).suffix(7).filter { $0.value != nil }.count >= 4 ? zoneSum(7, back: 7) : nil }
}

/// Figures the app already kept, but only deep in Settings.
struct BodyNumbers {
    /// Effort of the last 28 finished days, oldest first.
    let effort: [(day: String, value: Double?)]
    let load: DayMetrics.Load?
    let calories: [String: Double]
    let vo2: [Double]
    let signs: [HealthSigns.Reading]
}

struct TrendsData {
    let today: String
    let figures: [Figure: [String: Double]]
    let effort: [String: Double]
    let records: [PersonalRecord]
    let helpDays: Int
    let helpers: [Helper]
    let habits: [MorningCheck.Habit]
    let body: BodyNumbers
    var minutes: TrendsMinutes?
    var isEmpty: Bool { figures.values.allSatisfy(\.isEmpty) && effort.isEmpty }
    func of(_ f: Figure) -> [String: Double] { figures[f] ?? [:] }
}

// MARK: - The rules

enum TrendsMath {
    static let usualDays = 90
    /// A best is news only once there are two weeks behind it; before that every day would be one.
    static let recordMinDays = 14
    static let helpDays = 28
    /// Nights a month needs before its body age is steady.
    static let bodyAgeNights = 21

    /// Steps of a day still running would always look like a drop, so today is left out of them.
    static func read(_ series: [Figure: [String: Double]], today: String, period: TrendsPeriod) -> TrendsRead {
        let now: (String, String)
        let before: (String, String)
        switch period {
        case .week:
            now = (DayKey.shift(today, -6), today)
            before = (DayKey.shift(today, -13), DayKey.shift(today, -7))
        case .month:
            now = (DayKey.month(today) + "-01", today)
            let b = DayKey.bounds(month: DayKey.month(today, -1))
            before = (b.first, b.last)
        }
        return TrendsRead(figures: Figure.allCases.map { f in
            let all = series[f] ?? [:]
            func within(_ r: (String, String)) -> [Double] {
                all.filter { $0.key >= r.0 && $0.key <= r.1 && (f != .steps || $0.key != today) }.sorted { $0.key < $1.key }.map(\.value)
            }
            let n = within(now)
            let b = within(before)
            // Regularity already describes seven nights, so a week is read at its last night, not averaged again.
            let change: TrendCompare.Change?
            if f == .regularity && period == .week {
                if let x = b.last, let y = n.last { change = TrendCompare.change(before: x, now: y, rule: f.rule) } else { change = nil }
            } else { change = TrendCompare.compare(before: b, now: n, rule: f.rule) }
            return FigureRead(figure: f, now: change?.now ?? mean(n), change: change, usual: usual(all, today: today, f))
        })
    }

    static func usual(_ all: [String: Double], today: String, _ f: Figure) -> TrendCompare.Usual? {
        let from = DayKey.shift(today, -usualDays)
        return TrendCompare.usual(all.filter { $0.key >= from && $0.key <= today && (f != .steps || $0.key != today) }.map(\.value))
    }

    static func records(_ byKind: [RecordKind: [String: Double]], today: String) -> [PersonalRecord] {
        let month = DayKey.month(today)
        return RecordKind.allCases.compactMap { k in
            let days = (byKind[k] ?? [:]).filter { $0.key <= today }
            guard let best = TrendCompare.best(days, higherIsBetter: k.higher) else { return nil }
            return PersonalRecord(kind: k, best: best, thisMonth: days.count >= recordMinDays && best.day.hasPrefix(month))
        }
    }

    /// Habits the app can see by itself, split at the person's own middle day, and the ones answered each morning.
    static func helpers(recovery: [String: Double], sleep: [String: Double], bedtime: [String: Double], steps: [String: Double],
                        effort: [String: Double], habits: [MorningCheck.Habit]) -> [Helper] {
        func split(_ auto: AutoHabit, _ values: [String: Double], high: Bool, nextDay: Bool) -> Helper? {
            let sorted = values.values.sorted()
            if sorted.count < helpDays || recovery.count < helpDays { return nil }
            let mid = sorted[sorted.count / 2]
            func key(_ d: String) -> String { nextDay ? DayKey.shift(d, 1) : d }
            let with = Set(values.filter { high ? $0.value >= mid : $0.value < mid }.keys.map(key))
            let without = Set(values.keys.map(key)).subtracting(with)
            guard let e = BehaviorInsights.effect(behaviorDays: with, controlDays: without, outcomeByDay: recovery, behavior: auto.rawValue, outcome: "recovery"),
                  e.significant else { return nil }
            return Helper(auto: auto, name: auto.rawValue, delta: e.delta)
        }
        let own = [
            split(.moreSleep, sleep, high: true, nextDay: false), split(.earlyBed, bedtime, high: false, nextDay: false),
            split(.moreSteps, steps, high: true, nextDay: true), split(.hardDay, effort, high: true, nextDay: true),
        ].compactMap { $0 }
        // Answers are shown on their own rule, five days on each side, so the first ones come within weeks.
        let journal = habits.compactMap { h in h.delta.map { Helper(auto: nil, name: h.question, delta: $0) } }
        return Array((own + journal).filter { abs($0.delta) >= 1 }.sorted { abs($0.delta) > abs($1.delta) }.prefix(5))
    }

    /// Seven-night regularity on every day that has one, as a percentage.
    static func regularityByDay(_ nights: [SleepContext.Night]) -> [String: Double] {
        var out: [String: Double] = [:]
        for n in nights {
            let from = DayKey.shift(n.day, -6)
            if let r = SleepContext.regularity(nights.filter { $0.day >= from && $0.day <= n.day }) { out[n.day] = r * 100 }
        }
        return out
    }

    struct Person { let age: Double; let sex: String; let waistCm: Double }

    /// The month's body age, and the last six months on the same scale.
    static func bodyAge(days: [DailyMetric], steps: [String: Double], today: String, person: Person, vo2max: Double?, strong: Double?, strength: Double?) -> BodyAgeRead? {
        func median(_ a: [Double]) -> Double? { a.isEmpty ? nil : TrendCompare.quantile(a.sorted(), 0.5) }
        func inputs(_ end: String) -> VitalityEngine.Inputs {
            let from = DayKey.shift(end, -29)
            let part = days.filter { $0.day >= from && $0.day <= end }
            let hours = part.compactMap(\.totalSleepMin).filter { $0 > 0 }.map { $0 / 60 }
            return VitalityEngine.Inputs(
                chronoAge: person.age, restingHR: median(part.compactMap { $0.restingHr.map(Double.init) }),
                sleepHours: mean(hours), sleepConsistency: VitalityEngine.sleepConsistency(nightlyHours: hours),
                rmssd: median(part.compactMap(\.avgHrv)), rmssdNorm: VitalityEngine.rmssdNorm(forAge: person.age),
                steps: mean(steps.filter { $0.key >= from && $0.key <= end && $0.key != today }.map(\.value)))
        }
        var now = inputs(today)
        if let vo2max, person.waistCm > 0 {
            now.vo2max = vo2max
            now.expectedVO2max = BodyAge.expectedVo2max(age: person.age, sex: person.sex, waistCm: person.waistCm)
        }
        guard let full = BodyAge.compute(now, strongPerWeek: strong, strengthPerWeek: strength),
              // Past months have no zones, strength or VO2 max of their own: today's are held constant, so the line
              // only moves with what was really measured in each month.
              let base = BodyAge.compute(inputs(today), strongPerWeek: nil, strengthPerWeek: nil)?.body else { return nil }
        let history: [(month: String, age: Double)] = (0...5).reversed().compactMap { back in
            let m = DayKey.month(today, -back)
            if back == 0 { return (m, full.body) }
            let b = DayKey.bounds(month: m)
            if days.filter({ $0.day >= b.first && $0.day <= b.last && $0.restingHr != nil }).count < 5 { return nil }
            return BodyAge.compute(inputs(b.last), strongPerWeek: nil, strengthPerWeek: nil).map { (m, $0.body + (full.body - base)) }
        }
        let since = DayKey.shift(today, -29)
        return BodyAgeRead(result: full, inputs: now, strong: strong, strength: strength, history: history,
                           nights: days.filter { $0.day >= since && $0.day <= today && $0.restingHr != nil }.count)
    }

    /// The day's energy for the week ending `today`; nil on a day with neither a night nor enough heart rate.
    static func energyWeek(today: String, now: Int, days: [DailyMetric], rest: [String: Double], sessions: [CachedSleepSession],
                           heart: [HRBucket], maxHr: Double) -> [(day: String, value: DayEnergy.Day?)] {
        let week = weekEnding(today)
        let span = [DayKey.shift(today, -7)] + week
        let starts = span.map(dayStartSec)
        let split = span.indices.map { DayMetrics.mainAndNaps(sessions, dayStart: starts[$0], dayEnd: dayStartSec(DayKey.shift(span[$0], 1))) }
        let rowOf = Dictionary(days.map { ($0.day, $0) }, uniquingKeysWith: { _, b in b })
        func readings(_ a: Int, _ b: Int) -> Int { heart.reduce(0) { $0 + ($1.ts >= a && $1.ts < b ? 1 : 0) } }
        // The strap was off for the night: no sleep and no heart rate either. An ordinary night is assumed, since
        // the alternative is a person who never slept and reads 5 the whole next day.
        let assumed: [DayEnergy.Sleep] = span.indices.compactMap { i in
            let s = starts[i]
            if split[i].main != nil || s + 8 * 3_600 > now || readings(s, s + 6 * 3_600) >= 60 { return nil }
            return DayEnergy.Sleep(start: s, end: s + 7 * 3_600, recovery: nil, rest: nil)
        }
        let real: [DayEnergy.Sleep] = span.indices.compactMap { i in
            split[i].main.map { DayEnergy.Sleep(start: $0.effectiveStartTs, end: $0.endTs, recovery: rowOf[span[i]]?.recovery, rest: rest[span[i]]) }
        }
        let resting = mean(Array(days.compactMap { $0.restingHr.map(Double.init) }.suffix(14))) ?? 60
        let energy = DayEnergy.run(from: starts[0], to: now, dayStarts: starts, nights: real + assumed,
                                   naps: split.flatMap(\.naps).filter { $0.endTs >= $0.effectiveStartTs }.map { $0.effectiveStartTs...$0.endTs },
                                   heart: heart, resting: resting, maxHr: maxHr)
        // Without a scored night or any heart rate there is nothing to estimate from. Nor before the first
        // night: the level only means something once a night has set it, and a new strap read 5 all day.
        return week.indices.map { i in
            let slept = split.prefix(i + 2).contains { $0.main != nil }
            let known = split[i + 1].main != nil || readings(starts[i + 1], dayStartSec(DayKey.shift(week[i], 1))) >= 60
            return (week[i], slept && known && i + 1 < energy.count ? energy[i + 1] : nil)
        }
    }

    /// A number that stays the same between launches, to know when a saved day has to be worked out again.
    static func mark(_ text: String) -> Double {
        var h: UInt32 = 2_166_136_261
        for b in text.utf8 { h = (h ^ UInt32(b)) &* 16_777_619 }
        return Double(h)
    }
}

// MARK: - The store

@MainActor final class TrendsStore: ObservableObject {
    static let shared = TrendsStore()
    /// Our own per-day results, so a past day is worked out once.
    static let source = "tuup-day"
    static let bodyAgeKey = "body_age"

    @Published private(set) var data: TrendsData?
    private var running: Task<Void, Never>?
    private var again = false

    /// Works everything out again. A call that arrives meanwhile runs once more when the first one ends.
    func refresh(_ repo: Repository, _ profile: ProfileStore) async {
        if let running {
            again = true
            await running.value
            return
        }
        let task = Task {
            repeat {
                again = false
                await load(repo, profile)
            } while again
        }
        running = task
        await task.value
        running = nil
    }

    /// The newest age worked out here, as long as it is not old.
    static func latestBodyAge(_ repo: Repository) async -> Double? {
        let today = Repository.logicalDayKey(Date())
        let rows = try? await repo.storeHandle()?.metricSeries(deviceId: source, key: bodyAgeKey, from: DayKey.shift(today, -14), to: today)
        return rows?.max { $0.day < $1.day }?.value
    }

    private struct Base { let data: TrendsData; let days: [DailyMetric]; let rest: [String: Double]; let sessions: [CachedSleepSession] }

    private func load(_ repo: Repository, _ profile: ProfileStore) async {
        let today = Repository.logicalDayKey(Date())
        let base = await figures(repo, today)
        var shown = base.data
        if data?.today == today { shown.minutes = data?.minutes }
        data = shown
        shown.minutes = await minutes(repo, profile, base, today)
        data = shown
    }

    private func figures(_ repo: Repository, _ today: String) async -> Base {
        func series(_ key: String) async -> [String: Double] {
            Dictionary(await repo.resolvedSeries(key: key, source: "my-whoop").values.map { ($0.day, $0.value) }, uniquingKeysWith: { _, b in b })
        }
        let days = repo.days.filter { $0.day <= today }
        let estimated = await series("steps_est").filter { $0.key <= today }
        let rest = await series("sleep_performance")
        let sessions = await repo.allSleepSessions()
        let journal = await repo.journalEntries()
        let calories = await repo.exploreSeries(key: "energy_kcal", source: "my-whoop")
        let vo2 = await repo.exploreSeries(key: "vo2max_est", source: "my-whoop").map(\.value)
        let own = Set(repo.vitalRows.filter { $0.source == .noopComputed }.map(\.metric.day))
        let data = await Task.detached(priority: .utility) { () -> TrendsData in
            func pick(_ f: (DailyMetric) -> Double?) -> [String: Double] {
                var out: [String: Double] = [:]
                for d in days { if let v = f(d) { out[d.day] = v } }
                return out
            }
            let steps = estimated.merging(pick { $0.steps.flatMap { $0 > 0 ? Double($0) : nil } }) { _, b in b }
            let nights = SleepContext.nights(sessions, offsetSec: TimeZone.current.secondsFromGMT()).filter { $0.day <= today }
            let figures: [Figure: [String: Double]] = [
                .recovery: pick(\.recovery), .sleep: pick { $0.totalSleepMin.flatMap { $0 > 0 ? $0 : nil } }, .hrv: pick(\.avgHrv),
                .resting: pick { $0.restingHr.map(Double.init) }, .steps: steps, .regularity: TrendsMath.regularityByDay(nights),
            ]
            let effort = pick(\.strain)
            let recovery = figures[.recovery] ?? [:]
            let records = TrendsMath.records([
                .sleep: figures[.sleep] ?? [:], .recovery: recovery, .resting: figures[.resting] ?? [:], .hrv: figures[.hrv] ?? [:],
                .steps: steps, .effort: effort,
            ], today: today)
            // Bedtime counted from noon, so going to bed after midnight is later, not earlier.
            var bed: [String: Double] = [:]
            for s in sessions where s.endTs - s.effectiveStartTs >= 3 * 3_600 {
                let t = Calendar.current.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: TimeInterval(s.effectiveStartTs)))
                bed[Repository.localDayKey(Date(timeIntervalSince1970: TimeInterval(s.endTs)))] = Double(((t.hour ?? 0) * 60 + (t.minute ?? 0) + 720) % 1_440)
            }
            let habits = MorningCheck.habits(journal, outcome: recovery, today: today)
            let helpers = TrendsMath.helpers(recovery: recovery, sleep: figures[.sleep] ?? [:], bedtime: bed, steps: steps.filter { $0.key != today },
                                             effort: effort.filter { $0.key != today }, habits: habits)
            let span = (1...28).reversed().map { DayKey.shift(today, -$0) }.map { (day: $0, value: effort[$0]) }
            let body = BodyNumbers(effort: span, load: DayMetrics.load(span.map(\.value)),
                                   calories: Dictionary(calories.filter { $0.day <= today && $0.value > 0 }.map { ($0.day, $0.value) }, uniquingKeysWith: { _, b in b }),
                                   vo2: vo2, signs: HealthSigns.latest(days: days, today: today, own: own))
            return TrendsData(today: today, figures: figures, effort: effort, records: records, helpDays: recovery.count, helpers: helpers, habits: habits, body: body)
        }.value
        return Base(data: data, days: days, rest: rest, sessions: sessions)
    }

    private func minutes(_ repo: Repository, _ profile: ProfileStore, _ base: Base, _ today: String) async -> TrendsMinutes {
        let now = Int(Date().timeIntervalSince1970)
        func endOf(_ d: String) -> Int { min(dayStartSec(DayKey.shift(d, 1)), now) }
        let zones = profile.hrZoneSet
        let week = weekEnding(today)
        let sessions = base.sessions
        let asleep = sessions.filter { $0.endTs >= $0.effectiveStartTs }.map { $0.effectiveStartTs...$0.endTs }

        // One week and a day of one-minute heart rate serves the energy, the nights and the newest strong days.
        let from = dayStartSec(DayKey.shift(today, -7))
        let heart = await repo.hrBuckets(from: from, to: now, bucketSeconds: 60)
        func heartOf(_ d: String) -> [HRBucket] {
            let (a, b) = (dayStartSec(d), endOf(d))
            return heart.filter { $0.ts >= a && $0.ts < b }
        }

        // The strap can hold days from before the app; they are not this person's record here.
        let first = await BeforeTheApp.start(repo)
        func hidden(_ d: String) -> Bool { first?.hides(d) == true }
        var byZone: [(day: String, value: [Int]?)] = []
        for back in (0...27).reversed() {
            let d = DayKey.shift(today, -back)
            if hidden(d) {
                byZone.append((d, nil))
            } else if back < 7 {
                let h = heartOf(d)
                byZone.append((d, h.isEmpty ? nil : DayMetrics.zoneMinutes(h, zones: zones)))
            } else {
                let past = await pastZones(repo, d, dayStartSec(d), endOf(d), zones)
                byZone.append((d, past))
            }
        }
        let zoneDays = byZone
        let strong = zoneDays.map { (day: $0.day, value: $0.value.map { DayMetrics.strong(byZone: $0) }) }

        let (start, end) = (dayStartSec(today), endOf(today))
        let moved = await repo.gravitySamplesUnion(from: start, to: end)
        let todayHeart = heartOf(today)
        let still = await Task.detached(priority: .utility) { DayMetrics.still(gravity: moved, heart: todayHeart, asleep: asleep, dayStart: start, end: end) }.value
        var stillWeek: [(day: String, value: Int?)] = []
        for d in week {
            if d == today { stillWeek.append((d, still?.still)) } else if hidden(d) { stillWeek.append((d, nil)) } else {
                let past = await pastStill(repo, d, dayStartSec(d), endOf(d), asleep, heartOf(d))
                stillWeek.append((d, past))
            }
        }

        let workouts = await repo.workoutRows()
        let steps = base.data.of(.steps)
        let vo2max = await repo.exploreSeries(key: "vo2max_est", source: "my-whoop").last?.value
        let person = TrendsMath.Person(age: Double(profile.age), sex: profile.sex, waistCm: profile.waistCm)
        let (days, rest, strongDays) = (base.days, base.rest, strong.compactMap(\.value))
        let strongDone = strong
        let stillDone = stillWeek
        let out = await Task.detached(priority: .utility) { () -> TrendsMinutes in
            let nights = week.map { d -> (day: String, value: DayMetrics.Night?) in
                let main = DayMetrics.mainAndNaps(sessions, dayStart: dayStartSec(d), dayEnd: dayStartSec(DayKey.shift(d, 1))).main
                return (d, main.flatMap { DayMetrics.night(heart, start: $0.effectiveStartTs, end: $0.endTs, asleep: asleep, zones: zones) })
            }
            func minuteOf(_ sec: Int) -> Int {
                let c = Calendar.current.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: TimeInterval(sec)))
                return (c.hour ?? 0) * 60 + (c.minute ?? 0)
            }
            let since = dayStartSec(DayKey.shift(today, -90))
            let recent = workouts.filter { $0.startTs >= since }
            let body = TrendsMath.bodyAge(
                days: days, steps: steps, today: today, person: person, vo2max: vo2max,
                strong: strongDays.count < 14 ? nil : Double(strongDays.reduce(0) { $0 + $1.points }) * 7 / Double(strongDays.count),
                strength: recent.contains { DayMetrics.isStrength($0.sport) } ? DayMetrics.strengthPerWeek(recent, from: dayStartSec(DayKey.shift(today, -27)), days: 28) : nil)
            return TrendsMinutes(
                strong: strongDone, zones: zoneDays, zoneSet: zones, still: still, stillWeek: stillDone, night: nights.last?.value,
                nights: nights.map { n in (n.day, n.value.map { NightPoint(day: n.day, dropPct: $0.dropPct, lowMinute: minuteOf($0.lowSec)) }) },
                energy: TrendsMath.energyWeek(today: today, now: now, days: days, rest: rest, sessions: sessions, heart: heart, maxHr: zones.maxHR)
                    .map { ($0.day, first?.hides($0.day) == true ? nil : $0.value) },
                bodyAge: body)
        }.value
        if let b = out.bodyAge { await save(repo, today, [(Self.bodyAgeKey, b.result.body)]) }
        return out
    }

    private func saved(_ repo: Repository, _ day: String, _ key: String) async -> Double? {
        (try? await repo.storeHandle()?.metricSeries(deviceId: Self.source, key: key, from: day, to: day))?.first?.value
    }

    private func save(_ repo: Repository, _ day: String, _ rows: [(String, Double)]) async {
        _ = try? await repo.storeHandle()?.upsertMetricSeries(rows.map { MetricPoint(day: day, key: $0.0, value: $0.1) }, deviceId: Self.source)
    }

    func pastStrong(_ repo: Repository, _ day: String, _ start: Int, _ end: Int, _ zones: HRZoneSet) async -> DayMetrics.Strong? {
        await pastZones(repo, day, start, end, zones).map { DayMetrics.strong(byZone: $0) }
    }

    /// A past day is kept until the strap brings more of it or the zones change.
    private func pastZones(_ repo: Repository, _ day: String, _ start: Int, _ end: Int, _ zones: HRZoneSet) async -> [Int]? {
        let print = await repo.hrFingerprintUnion(from: start, to: end - 1)
        let mark = TrendsMath.mark("2|\(print)|\(zones.zones.map(\.lower))")
        if await saved(repo, day, "strong_mark") == mark {
            if await saved(repo, day, "strong_moderate") ?? -1 < 0 { return nil }
            var out: [Int] = []
            for z in 1...5 { out.append(Int(await saved(repo, day, "zone_\(z)") ?? 0)) }
            return out
        }
        let rows = await repo.hrBuckets(from: start, to: end - 1, bucketSeconds: 60)
        let byZone = rows.isEmpty ? nil : DayMetrics.zoneMinutes(rows, zones: zones)
        let s = byZone.map { DayMetrics.strong(byZone: $0) }
        await save(repo, day, (0..<5).map { ("zone_\($0 + 1)", Double(byZone?[$0] ?? 0)) } + [
            ("strong_moderate", s.map { Double($0.moderate) } ?? -1), ("strong_vigorous", Double(s?.vigorous ?? 0)), ("strong_mark", mark),
        ])
        return byZone
    }

    private func pastStill(_ repo: Repository, _ day: String, _ start: Int, _ end: Int, _ asleep: [ClosedRange<Int>], _ heart: [HRBucket]) async -> Int? {
        let moves = await repo.gravityFingerprintUnion(from: start, to: end - 1)
        let beats = await repo.hrFingerprintUnion(from: start, to: end - 1)
        let sleeps = asleep.filter { $0.upperBound > start && $0.lowerBound < end }.map { "\($0.lowerBound)-\($0.upperBound)" }
        let mark = TrendsMath.mark("1|\(moves)|\(beats)|\(sleeps)")
        if await saved(repo, day, "still_mark") == mark {
            let v = await saved(repo, day, "still_min") ?? -1
            return v < 0 ? nil : Int(v)
        }
        let moved = await repo.gravitySamplesUnion(from: start, to: end - 1)
        let v = await Task.detached(priority: .utility) { DayMetrics.still(gravity: moved, heart: heart, asleep: asleep, dayStart: start, end: end)?.still }.value
        await save(repo, day, [("still_min", v.map(Double.init) ?? -1), ("still_mark", mark)])
        return v
    }
}
