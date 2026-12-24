import Foundation

// Steady baseline (Tup): the usual level and spread read from all nights at once.
// Twin of the Kotlin `Baselines.steady`.
extension Baselines {

    /// The night Recovery shows its first number. Before it the score is only "calibrating", everywhere.
    public static let minNightsRecovery: Int = minNightsTrust

    /// Nights a steady baseline looks back over.
    public static let steadyWindowDays: Int = 60

    /// A night this many nights ago counts half as much as the newest one.
    private static let steadyHalfLife: Double = 21.0

    /// How many nights the starting guess of the spread is worth.
    private static let steadyPriorNights: Double = 6.0

    /// Nights from another app needed before their spread is believed, and the most they can be worth.
    private static let lentMinNights = 7
    private static let lentMaxWeight = 14

    /// Where the spread starts, as a share of the level, for HRV: it varies in proportion to itself.
    private static let steadyHrvPriorShare: Double = 0.15

    /// The usual level and how far nights normally stray from it, read from all of `values` at once.
    ///
    /// `foldHistory` starts the spread at its floor and lifts it with a half-life of 21 nights, so inside
    /// the 21 nights Recovery used to read it never reached the spread of somebody whose HRV really varies:
    /// every night looked more extreme than it was. Here the spread is measured directly, leaning on a
    /// starting guess that fades as nights come in. One freak night is pulled in to three spreads.
    ///
    /// `dayKeys`, when given, runs parallel to `values`, and nights before `baselineEpoch` are dropped.
    ///
    /// `lent` are nights another app measured. They only say how much this person varies, as a share of the
    /// level, and stand in for the level until `minNightsSeed` own nights exist. They never count as learned.
    public static func steady(_ values: [Double?], cfg: MetricCfg, dayKeys: [String]? = nil,
                              baselineEpoch: Double = 0.0, lent: [Double] = []) -> BaselineState {
        let kept: [Double?]
        if let dayKeys, baselineEpoch > 0 {
            kept = zip(dayKeys, values).filter { night in
                guard let d = isoEpochDay(night.0) else { return true }
                return Double(d) * 86_400.0 >= baselineEpoch
            }.map { $0.1 }
        } else {
            kept = values
        }
        let range = cfg.minVal...cfg.maxVal
        let valid = kept.compactMap { $0 }.filter { range.contains($0) }
        let other = pulledIn(lent.filter { range.contains($0) }, cfg: cfg)
        let bridge = valid.count < minNightsSeed && other.count >= minNightsSeed
        if valid.isEmpty && !bridge { return foldHistory([], cfg: cfg) }
        let otherMean = other.isEmpty ? 0.0 : other.reduce(0, +) / Double(other.count)

        if valid.isEmpty {
            return BaselineState(baseline: otherMean,
                                 spread: max(cfg.floorSpread, spreadOf(other, mean: otherMean)) / 1.253,
                                 nValid: 0, nightsSinceUpdate: 0, status: .provisional)
        }

        var missed = 0
        for value in kept.reversed() {
            if let value, range.contains(value) { break }
            missed += 1
        }

        let nights = pulledIn(valid, cfg: cfg)
        let fade = pow(0.5, 1.0 / steadyHalfLife)
        var sum = 0.0
        var weight = 0.0
        for v in nights {
            sum = sum * fade + v
            weight = weight * fade + 1.0
        }
        let own = sum / weight
        var center = own
        if bridge {
            let ownPart = own * Double(valid.count)
            let otherPart = otherMean * Double(minNightsSeed - valid.count)
            center = (ownPart + otherPart) / Double(minNightsSeed)
        }
        let known = other.count >= lentMinNights && otherMean > 0
        let guess: Double
        if known {
            guess = spreadOf(other, mean: otherMean) / otherMean * center
        } else if cfg == hrvCfg {
            guess = max(cfg.floorSpread, steadyHrvPriorShare * center)
        } else {
            guess = 1.253 * cfg.floorSpread
        }
        let worth: Double = known ? Double(min(other.count, lentMaxWeight)) : steadyPriorNights
        var squares = 0.0
        for v in nights { squares += (v - own) * (v - own) }
        let sd = ((worth * guess * guess + squares) / (worth + Double(nights.count) - 1.0)).squareRoot()
        return BaselineState(baseline: center, spread: max(cfg.floorSpread, sd) / 1.253, nValid: valid.count,
                             nightsSinceUpdate: missed,
                             status: bridge ? .provisional : computeStatus(nValid: valid.count, nightsSinceUpdate: missed))
    }

    /// `values` with the freak ones brought to three spreads from the middle.
    private static func pulledIn(_ values: [Double], cfg: MetricCfg) -> [Double] {
        if values.isEmpty { return values }
        let middle = middleOf(values)
        let reach = winsorK * max(cfg.floorSpread, 1.4826 * middleOf(values.map { abs($0 - middle) }))
        return values.map { min(max($0, middle - reach), middle + reach) }
    }

    private static func spreadOf(_ values: [Double], mean: Double) -> Double {
        if values.count < 2 { return 0 }
        var squares = 0.0
        for v in values { squares += (v - mean) * (v - mean) }
        return (squares / Double(values.count - 1)).squareRoot()
    }

    private static func middleOf(_ values: [Double]) -> Double {
        let s = values.sorted()
        let half = s.count / 2
        return s.count % 2 == 1 ? s[half] : (s[half - 1] + s[half]) / 2
    }
}
