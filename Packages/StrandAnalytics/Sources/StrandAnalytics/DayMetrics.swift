import Foundation
import WhoopProtocol
import WhoopStore

/// Figures read from a day's own minutes: strong minutes, time sitting still and the night's heart.
/// Heart rate comes in one-minute means, so a stray second never counts as a minute of effort.
/// Twin of the Kotlin `DayMetrics`.
public enum DayMetrics {

    // MARK: - Strong minutes

    public static let weeklyGoal = 150

    /// Minutes of moderate (zones 2 and 3) and vigorous (zones 4 and 5) effort; a vigorous one counts twice.
    public struct Strong: Equatable, Sendable {
        public let moderate: Int
        public let vigorous: Int
        public init(_ moderate: Int, _ vigorous: Int) { self.moderate = moderate; self.vigorous = vigorous }
        public var points: Int { moderate + 2 * vigorous }
    }

    public static func strong(_ minutes: [HRBucket], zones: HRZoneSet) -> Strong { strong(byZone: zoneMinutes(minutes, zones: zones)) }

    public static func strong(byZone z: [Int]) -> Strong { Strong(z[1] + z[2], z[3] + z[4]) }

    /// Minutes in each heart zone, zone 1 first. Below zone 1 is not counted.
    public static func zoneMinutes(_ minutes: [HRBucket], zones: HRZoneSet) -> [Int] {
        var out = [Int](repeating: 0, count: 5)
        for m in minutes {
            let z = zones.zoneNumber(forBPM: m.bpm)
            if z > 0 { out[z - 1] += 1 }
        }
        return out
    }

    // MARK: - Training load

    /// The last seven days' mean effort against the last 28's. Between `easing` and `heavy` the body keeps up.
    public struct Load: Equatable, Sendable {
        public static let easing = 80
        public static let heavy = 130
        public let week: Double
        public let month: Double
        public var pct: Int { Int((week / month * 100).rounded()) }
        public var level: Int { pct < Self.easing ? -1 : pct < Self.heavy ? 0 : 1 }
    }

    public static let loadDays = 14

    /// `effort` holds the finished days of the last 28, oldest first, nil where there is none.
    public static func load(_ effort: [Double?]) -> Load? {
        let known = effort.compactMap { $0 }
        let week = effort.suffix(7).compactMap { $0 }
        let mean = known.reduce(0, +) / Double(max(known.count, 1))
        if known.count < loadDays || week.count < 4 || mean <= 0 { return nil }
        return Load(week: week.reduce(0, +) / Double(week.count), month: mean)
    }

    // MARK: - Still time

    /// Mean wrist movement in a minute, in g: at a desk about 0.05 to 0.10, walking 0.20 and up.
    public static let stillBelowG = 0.10
    public static let activeFromG = WorkoutDetector.motionThreshold

    /// A stretch of stillness survives this many lighter minutes; walking always ends it.
    public static let bridgeMinutes = 2
    public static let minPeriodMinutes = 20
    public static let movingHourMinutes = 10

    /// With heart rate in the day, minutes this far from any reading are the strap off the wrist.
    public static let wornReachMinutes = 5

    public struct Period: Equatable, Sendable {
        public let start: Int
        public let end: Int
        public var minutes: Int { (end - start) / 60 }
    }

    /// `movingByHour` starts at `firstHour`; an hour with no reading at all is nil.
    public struct Still: Equatable, Sendable {
        public let still: Int
        public let light: Int
        public let active: Int
        public let firstHour: Int
        public let movingByHour: [Int?]
        public let periods: [Period]
        public var longest: Period? {
            var best: Period?
            for p in periods where p.minutes > (best?.minutes ?? -1) { best = p }
            return best
        }
        public var movingHours: Int { movingByHour.filter { ($0 ?? 0) >= DayMetrics.movingHourMinutes }.count }
        public var knownHours: Int { movingByHour.filter { $0 != nil }.count }
    }

    private enum State { case none, still, light, active }

    public static func still(gravity: [GravitySample], heart: [HRBucket], asleep: [ClosedRange<Int>], dayStart: Int, end: Int) -> Still? {
        let n = (min(end, dayStart + 90_000) - dayStart) / 60
        if n <= 0 || gravity.count < 2 { return nil }
        var sum = [Double](repeating: 0, count: n)
        var count = [Int](repeating: 0, count: n)
        for p in WorkoutDetector.activitySeries(gravity) where p.ts >= dayStart {
            let i = (p.ts - dayStart) / 60
            if i < n { sum[i] += p.intensity; count[i] += 1 }
        }
        var worn = [Bool](repeating: heart.count < 60, count: n)
        if heart.count >= 60 {
            for b in heart {
                let i = (b.ts - dayStart) / 60
                for k in (i - wornReachMinutes)...(i + wornReachMinutes) where k >= 0 && k < n { worn[k] = true }
            }
        }
        var state: [State] = (0..<n).map { i in
            let t = dayStart + i * 60
            if count[i] == 0 || !worn[i] || asleep.contains(where: { $0.contains(t) }) { return .none }
            let v = sum[i] / Double(count[i])
            return v <= stillBelowG ? .still : v <= activeFromG ? .light : .active
        }
        // Reaching for a glass does not end an hour in the chair.
        var i = 0
        while i < n {
            if state[i] != .light { i += 1; continue }
            var j = i
            while j < n && state[j] == .light { j += 1 }
            if j - i <= bridgeMinutes && i > 0 && j < n && state[i - 1] == .still && state[j] == .still {
                for k in i..<j { state[k] = .still }
            }
            i = j
        }
        guard let first = state.firstIndex(where: { $0 != .none }), let last = state.lastIndex(where: { $0 != .none }) else { return nil }
        var periods: [Period] = []
        i = 0
        while i < n {
            if state[i] != .still { i += 1; continue }
            var j = i
            while j < n && state[j] == .still { j += 1 }
            if j - i >= minPeriodMinutes { periods.append(Period(start: dayStart + i * 60, end: dayStart + j * 60)) }
            i = j
        }
        let hours: [Int?] = (first / 60...last / 60).map { h in
            let part = state[(h * 60)..<min(n, h * 60 + 60)]
            return part.allSatisfy { $0 == .none } ? nil : part.filter { $0 == .light || $0 == .active }.count
        }
        return Still(still: state.filter { $0 == .still }.count, light: state.filter { $0 == .light }.count,
                     active: state.filter { $0 == .active }.count, firstHour: first / 60, movingByHour: hours, periods: periods)
    }

    // MARK: - The heart at night

    /// Local minutes after midnight between which the lowest point is "the middle of the night".
    public static let middleOfNight = 120...300

    public struct Point: Equatable, Sendable {
        public let ts: Int
        public let v: Double
        public init(_ ts: Int, _ v: Double) { self.ts = ts; self.v = v }
    }

    public struct Night: Equatable, Sendable {
        public let start: Int
        public let end: Int
        public let awakeBpm: Double
        public let asleepBpm: Double
        public let dropPct: Double
        public let lowBpm: Double
        public let lowSec: Int
        public let curve: [Point]
    }

    /// The main sleep against the sixteen hours before it. Minutes of effort are left out of "awake", so a
    /// hard workout does not make the night look calmer than it was.
    public static func night(_ heart: [HRBucket], start: Int, end: Int, asleep: [ClosedRange<Int>], zones: HRZoneSet) -> Night? {
        guard end / 60 > start / 60 else { return nil }
        var byMinute: [Int: Double] = [:]
        for b in heart { byMinute[b.ts / 60] = b.bpm }
        let awake: [Double?] = (start / 60 - 960..<start / 60).map { m in
            guard let v = byMinute[m], zones.zoneNumber(forBPM: v) < 2, !asleep.contains(where: { $0.contains(m * 60) }) else { return nil }
            return v
        }
        let sleep: [Double?] = (start / 60..<end / 60).map { byMinute[$0] }
        guard let r = SleepHeartRateContrast.evaluate(wakeHR: awake, primarySleepHR: sleep, minimumValidSamples: 60) else { return nil }
        var curve: [Point] = []
        for k in 0...(sleep.count - 1) / 10 {
            let v = sleep[(k * 10)..<min(sleep.count, k * 10 + 10)].compactMap { $0 }
            if v.count >= 3 { curve.append(Point(start + k * 600 + 300, TrendCompare.mean(v))) }
        }
        guard var low = curve.first else { return nil }
        for p in curve where p.v < low.v { low = p }
        return Night(start: start, end: end, awakeBpm: r.wakeMeanBpm, asleepBpm: r.sleepMeanBpm, dropPct: r.sleepReductionPercent,
                     lowBpm: low.v, lowSec: low.ts, curve: curve)
    }

    // MARK: - Shared

    /// The longest sleep ending inside the day, and the rest as naps.
    public static func mainAndNaps(_ sessions: [CachedSleepSession], dayStart: Int, dayEnd: Int) -> (main: CachedSleepSession?, naps: [CachedSleepSession]) {
        func span(_ s: CachedSleepSession) -> Int { s.endTs - s.effectiveStartTs }
        let mine = sessions.filter { $0.endTs >= dayStart && $0.endTs < dayEnd && span($0) > 0 }
        var at: Int?
        for i in mine.indices where span(mine[i]) > (at.map { span(mine[$0]) } ?? 0) { at = i }
        if let k = at, span(mine[k]) < 3 * 3_600 { at = nil }
        return (at.map { mine[$0] }, mine.indices.filter { $0 != at }.map { mine[$0] })
    }

    private static let strengthWords = ["strength", "weight", "powerlift", "bodybuild", "functional fitness", "crossfit", "força", "muscula", "calisthenics", "pilates"]

    public static func isStrength(_ sport: String) -> Bool {
        let s = sport.lowercased()
        return strengthWords.contains { s.contains($0) }
    }

    /// Minutes of logged strength work a week over the last `days` days.
    public static func strengthPerWeek(_ workouts: [WorkoutRow], from: Int, days: Int) -> Double {
        workouts.filter { $0.startTs >= from && isStrength($0.sport) }
            .reduce(0) { $0 + ($1.durationS ?? Double($1.endTs - $1.startTs)) / 60 } / Double(days) * 7
    }
}
