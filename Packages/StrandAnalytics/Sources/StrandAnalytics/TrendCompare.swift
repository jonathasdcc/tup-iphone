import Foundation

/// The numbers behind the Trends tab: one period against the one before it, what is usual for this person,
/// and personal bests. Pure maths over "yyyy-MM-dd" keyed daily values; days with no reading are absent.
/// Twin of the Kotlin `TrendCompare`.
public enum TrendCompare {

    /// Fewer readings than this on either side and the two periods are not compared.
    public static let minPerSide = 3

    /// Readings needed before a usual range means anything.
    public static let minForUsual = 7

    /// How a figure is judged. `same` is the change, in the figure's own unit, too small to mention.
    public struct Rule: Equatable, Sendable {
        public let higherIsBetter: Bool
        public let same: Double
        public init(_ higherIsBetter: Bool, _ same: Double) { self.higherIsBetter = higherIsBetter; self.same = same }
    }

    public enum Verdict: Sendable { case better, same, worse }

    public struct Change: Equatable, Sendable {
        public let before: Double
        public let now: Double
        public let verdict: Verdict
        public let weight: Double
        public var delta: Double { now - before }
    }

    public static func compare(before: [Double], now: [Double], rule: Rule) -> Change? {
        if before.count < minPerSide || now.count < minPerSide { return nil }
        return change(before: mean(before), now: mean(now), rule: rule)
    }

    /// `weight` is the change counted in "too small to mention" steps, so different figures can be ranked.
    public static func change(before: Double, now: Double, rule: Rule) -> Change {
        let d = now - before
        let verdict: Verdict = abs(d) < rule.same ? .same : (d > 0) == rule.higherIsBetter ? .better : .worse
        return Change(before: before, now: now, verdict: verdict, weight: abs(d) / rule.same)
    }

    /// The middle 60 % of the person's own days, with the smallest and largest seen for the scale.
    public struct Usual: Equatable, Sendable {
        public let low: Double
        public let high: Double
        public let min: Double
        public let max: Double
        public init(low: Double, high: Double, min: Double, max: Double) {
            self.low = low; self.high = high; self.min = min; self.max = max
        }
        /// 0 to 1 on a bar whose middle third is the usual range.
        public func position(_ v: Double) -> Double {
            let span = high - low
            if span <= 0 { return v < low ? 0.2 : v > high ? 0.8 : 0.5 }
            return Swift.min(1, Swift.max(0, 1.0 / 3 + (v - low) / span / 3))
        }
    }

    public static func usual(_ values: [Double]) -> Usual? {
        if values.count < minForUsual { return nil }
        let s = values.sorted()
        return Usual(low: quantile(s, 0.2), high: quantile(s, 0.8), min: s[0], max: s[s.count - 1])
    }

    public enum Standing: Sendable { case normal, great, low, high }

    public static func standing(_ v: Double, _ usual: Usual, higherIsBetter: Bool) -> Standing {
        if v >= usual.low && v <= usual.high { return .normal }
        if (v > usual.high) == higherIsBetter { return .great }
        return v > usual.high ? .high : .low
    }

    /// `sorted` must not be empty.
    public static func quantile(_ sorted: [Double], _ q: Double) -> Double {
        let x = Double(sorted.count - 1) * q
        let i = Int(x.rounded(.down))
        let j = Swift.min(i + 1, sorted.count - 1)
        return sorted[i] + (sorted[j] - sorted[i]) * (x - Double(i))
    }

    public static func mean(_ v: [Double]) -> Double { v.isEmpty ? 0 : v.reduce(0, +) / Double(v.count) }

    public struct Best: Equatable, Sendable {
        public let day: String
        public let value: Double
    }

    /// The best day so far; on a tie the first one keeps the record.
    public static func best(_ byDay: [String: Double], higherIsBetter: Bool) -> Best? {
        var b: Best?
        for (d, v) in byDay.sorted(by: { $0.key < $1.key }) {
            if let kept = b, higherIsBetter ? v <= kept.value : v >= kept.value { continue }
            b = Best(day: d, value: v)
        }
        return b
    }
}
