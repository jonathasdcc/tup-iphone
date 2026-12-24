import Foundation
import WhoopStore

/// Energy, 0 to 100: a night fills it, being awake, effort and tension spend it (Tup).
///
/// Our own estimate, tuned so an ordinary day ends near 30: the night brings it to a mix of that morning's
/// Recovery and Sleep scores, sixteen waking hours cost about 26, a hard 45 minutes about 18.
/// Twin of the Kotlin `DayMetrics.Energy`.
public enum DayEnergy {
    public static let coldStart = 35.0
    public static let floor = 5.0
    public static let awakePerMin = 1.6 / 60
    /// Effort starts at this share of the way from resting to maximum heart rate.
    public static let effortFrom = 0.40
    public static let effortBasePerMin = 0.10
    public static let effortSlope = 0.90
    /// Tension: sitting still with the heart this far above the day's calm level (DaytimeStress uses the same margin).
    public static let tensionBpm = DaytimeStress.baselineRelativeHighMarginBPM
    public static let tensionPerMin = 0.05
    public static let napPerMin = 0.20

    /// One main night and the scores it earned, both 0 to 100.
    public struct Sleep: Equatable, Sendable {
        public let start: Int
        public let end: Int
        public let recovery: Double?
        public let rest: Double?
        public init(start: Int, end: Int, recovery: Double?, rest: Double?) {
            self.start = start; self.end = end; self.recovery = recovery; self.rest = rest
        }
    }

    public struct Flow: Equatable, Sendable {
        public let start: Double, sleep: Double, routine: Double, effort: Double, tension: Double, pause: Double, end: Double
    }

    public struct Day: Equatable, Sendable {
        public let curve: [DayMetrics.Point]
        public let wake: Double?
        public let now: Double
        public let high: Double
        public let low: Double
        public let flow: Flow
        /// Level expected at 23h, nil once it is past.
        public let late: Double?
    }

    private enum Kind { case sleep, routine, effort, tension, pause }

    /// Runs minute by minute from `from` and reports the days starting at `dayStarts`. `heart` is one-minute means
    /// over the same stretch; a minute with none costs only the plain hour of being awake.
    public static func run(from: Int, to: Int, dayStarts: [Int], nights: [Sleep], naps: [ClosedRange<Int>],
                           heart: [HRBucket], resting: Double, maxHr: Double) -> [Day?] {
        func dayOf(_ t: Int) -> Int { dayStarts.lastIndex { t >= $0 } ?? -1 }
        var bpm: [Int: Double] = [:]
        var awake: [Int: [Double]] = [:]
        for b in heart {
            bpm[b.ts / 60] = b.bpm
            if !nights.contains(where: { b.ts >= $0.start && b.ts <= $0.end }) { awake[dayOf(b.ts), default: []].append(b.bpm) }
        }
        let calm = awake.compactMapValues { v in v.count < 60 ? nil : TrendCompare.quantile(v.sorted(), 0.25) }
        var level = coldStart
        let first = from / 60
        let size = to / 60 - first
        if size <= 0 { return dayStarts.map { _ in nil } }
        var levels = [Double](repeating: 0, count: size)
        var kind = [Kind](repeating: .routine, count: size)
        var extra = [Double](repeating: 0, count: size)
        var night: Sleep?
        var gain = 0.0
        for i in 0..<size {
            let t = (first + i) * 60
            let before = level
            let n = nights.first { t >= $0.start && t < $0.end }
            if let n {
                if n != night {
                    let score = [n.recovery.map { ($0, 0.6) }, n.rest.map { ($0, 0.4) }].compactMap { $0 }
                    let target = score.isEmpty ? 60 : score.reduce(0) { $0 + $1.0 * $1.1 } / score.reduce(0) { $0 + $1.1 }
                    let top = min(100, max(20, max(target, min(level + 8, 100))))
                    gain = (top - level) / max(1, Double(n.end - t) / 60)
                }
                level += gain
                kind[i] = .sleep
            } else if naps.contains(where: { $0.contains(t) }) {
                level += napPerMin
                kind[i] = .pause
            } else {
                let v = bpm[t / 60]
                let share = v.map { ($0 - resting) / max(40, maxHr - resting) } ?? 0
                if share >= effortFrom {
                    kind[i] = .effort
                    extra[i] = effortBasePerMin + (share - effortFrom) * effortSlope
                } else if let v, let ref = calm[dayOf(t)], v > ref + tensionBpm {
                    kind[i] = .tension
                    extra[i] = tensionPerMin
                }
                level -= awakePerMin + extra[i]
            }
            night = n
            level = min(100, max(floor, level))
            // At the floor there is nothing left to spend, so only what really left the level is counted.
            if kind[i] != .sleep && kind[i] != .pause { extra[i] = min(extra[i], max(0, before - level)) }
            levels[i] = level
        }
        return dayStarts.indices.map { d in
            let start = dayStarts[d]
            let a = max(0, start / 60 - first)
            let end = d + 1 < dayStarts.count ? dayStarts[d + 1] : start + 86_400
            let b = min(end / 60 - first, size)
            if b - a < 30 { return nil }
            let mainNight = nights.last { $0.end > start && $0.end <= (first + b) * 60 }
            var sleep = 0.0, routine = 0.0, effort = 0.0, tension = 0.0, pause = 0.0
            for i in a..<b {
                let step = levels[i] - (i == 0 ? coldStart : levels[i - 1])
                switch kind[i] {
                case .sleep: sleep += step
                case .pause: pause += step
                case .routine: routine -= step
                case .effort: effort += extra[i]; routine -= step + extra[i]
                case .tension: tension += extra[i]; routine -= step + extra[i]
                }
            }
            let part = levels[a..<b]
            var curve = stride(from: a, to: b, by: 10).map { DayMetrics.Point((first + $0) * 60, levels[$0]) }
            curve.append(DayMetrics.Point((first + b - 1) * 60, levels[b - 1]))
            let late = start + 23 * 3_600
            let now = (first + b) * 60
            let woke = mainNight.map { $0.end / 60 - first - 1 }
            return Day(
                curve: curve, wake: woke.flatMap { levels.indices.contains($0) ? levels[$0] : nil },
                now: levels[b - 1], high: part.max() ?? 0, low: part.min() ?? 0,
                flow: Flow(start: a == 0 ? levels[0] : levels[a - 1], sleep: sleep, routine: routine, effort: effort, tension: tension, pause: pause, end: levels[b - 1]),
                late: now >= late ? nil : max(floor, levels[b - 1] - Double(late - now) / 60 * awakePerMin))
        }
    }

    /// The flow in whole points that still add up: the largest rounding error goes to the largest piece.
    public static func whole(_ f: Flow) -> [Int] {
        func r(_ v: Double) -> Int { Int((v + 0.5).rounded(.down)) }
        let parts = [f.sleep, -f.routine, -f.effort, -f.tension, f.pause]
        var out = parts.map(r)
        let off = r(f.end) - r(f.start) - out.reduce(0, +)
        if off != 0, let k = parts.indices.max(by: { abs(parts[$0]) < abs(parts[$1]) }) { out[k] += off }
        return [r(f.start)] + out + [r(f.end)]
    }
}
