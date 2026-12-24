import Foundation
import WhoopProtocol
import WhoopStore

/// Why a score reads what it reads: every input of Recovery, Sleep and Effort with the points it brought,
/// always adding up to the number on screen. It explains the scorers and never changes them. When a score
/// cannot be rebuilt from its inputs (an imported one, say) there is no answer rather than an invented one.
/// Twin of the Kotlin `ScoreReasons`.
public enum ScoreReasons {

    /// `shares` as whole numbers that add up to `total` exactly: each is rounded down and the units left
    /// over go to the largest remainders.
    public static func wholeShares(_ shares: [Double], total: Int) -> [Int] {
        if shares.isEmpty { return [] }
        var out = shares.map { Int($0.rounded(.down)) }
        func remainder(_ i: Int) -> Double { shares[i] - shares[i].rounded(.down) }
        let order = shares.indices.sorted { remainder($0) != remainder($1) ? remainder($0) > remainder($1) : $0 < $1 }
        let left = total - out.reduce(0, +)
        for i in 0..<abs(left) {
            let at = left > 0 ? order[i % order.count] : order[order.count - 1 - i % order.count]
            out[at] += left > 0 ? 1 : -1
        }
        return out
    }

    // MARK: - Recovery

    public enum RecoveryInput: CaseIterable, Sendable { case hrv, resting, sleep, breath, skin }

    /// `points` and `weight` are nil when the input was not measured, so it took no part in the score.
    public struct RecoveryPart: Equatable, Sendable {
        public let input: RecoveryInput
        public let points: Int?
        public let value: Double?
        public let usual: Double?
        public let weight: Double?
    }

    /// `start` is the score of a night exactly at the person's usual; `parts` carry it to `total`.
    public struct Recovery: Equatable, Sendable {
        public let start: Int
        public let parts: [RecoveryPart]
        public let total: Int
    }

    /// A rebuilt score further than this from the stored one was not made from these inputs.
    private static let tolerance = 1.5

    /// Recovery adds weighted z-scores and bends the sum through a curve. Each input gets its share of the
    /// climb from the usual night to tonight: its part of the sum times the average slope of the curve on
    /// the way. Shares therefore add up exactly, and stay small when good and bad inputs cancel out.
    public static func recovery(shown: Double, hrv: Double, resting: Double, breath: Double?, sleep: Double?, skin: Double?,
                                hrvBase: BaselineState, restingBase: BaselineState?, breathBase: BaselineState?) -> Recovery? {
        guard hrvBase.usable else { return nil }
        typealias Base = RecoveryScorer.DriverBaseline
        let resting0 = restingBase.flatMap { $0.usable ? $0 : nil }
        guard let rebuilt = RecoveryScorer.recovery(
            hrv: hrv, rhr: resting, resp: breath, hrvBaseline: Base(hrvBase), rhrBaseline: resting0.map { Base($0) },
            respBaseline: breathBase.map { Base($0) }, sleepPerf: sleep, skinTempDev: skin), abs(rebuilt - shown) <= tolerance else { return nil }

        struct Term { let input: RecoveryInput; let z: Double; let weight: Double; let value: Double; let usual: Double }
        var terms = [Term(input: .hrv, z: RecoveryScorer.zScore(hrv, mean: hrvBase.baseline, spread: hrvBase.spread),
                          weight: RecoveryScorer.wHRV, value: hrv, usual: hrvBase.baseline)]
        if let b = resting0 {
            terms.append(Term(input: .resting, z: RecoveryScorer.zScore(b.baseline, mean: resting, spread: b.spread),
                              weight: RecoveryScorer.wRHR, value: resting, usual: b.baseline))
        }
        if let sleep {
            terms.append(Term(input: .sleep, z: (sleep - RecoveryScorer.sleepPerfCenter) / RecoveryScorer.sleepPerfScale,
                              weight: RecoveryScorer.wSleep, value: sleep * 100, usual: RecoveryScorer.sleepPerfCenter * 100))
        }
        if let breath, let b = breathBase {
            terms.append(Term(input: .breath, z: RecoveryScorer.zScore(b.baseline, mean: breath, spread: b.spread),
                              weight: RecoveryScorer.wResp, value: breath, usual: b.baseline))
        }
        if let skin {
            terms.append(Term(input: .skin, z: -abs(skin) / RecoveryScorer.skinTempScaleC, weight: RecoveryScorer.wSkinTemp, value: skin, usual: 0))
        }
        let weights = terms.reduce(0) { $0 + $1.weight }
        let sum = terms.reduce(0) { $0 + $1.z * $1.weight } / weights
        let usualNight = RecoveryScorer.logisticScore(compositeZ: 0)
        // At a sum of zero the average slope is the slope of the curve there: k * p * (1 - p), in points.
        let slope = abs(sum) > 1e-6 ? (RecoveryScorer.logisticScore(compositeZ: sum) - usualNight) / sum
            : RecoveryScorer.logisticK * usualNight * (1 - usualNight / 100)

        let start = Int(usualNight.rounded())
        let total = Int(shown.rounded())
        let points = wholeShares(terms.map { $0.z * $0.weight / weights * slope }, total: total - start)
        let parts = RecoveryInput.allCases.map { input -> RecoveryPart in
            guard let i = terms.firstIndex(where: { $0.input == input }) else {
                return RecoveryPart(input: input, points: nil, value: nil, usual: nil, weight: nil)
            }
            return RecoveryPart(input: input, points: points[i], value: terms[i].value, usual: terms[i].usual, weight: terms[i].weight / weights)
        }
        return Recovery(start: start, parts: parts, total: total)
    }

    /// The reasons behind the Recovery of `day`, against the baselines it was scored with.
    public static func recovery(day: DailyMetric?, baselines: ChargeBaselines.Resolved?) -> Recovery? {
        guard let day, let base = baselines?.forDay(day.day), let shown = day.recovery, let hrv = day.avgHrv,
              let resting = day.restingHr, let hrvBase = base.hrv else { return nil }
        return recovery(shown: shown, hrv: hrv, resting: Double(resting), breath: day.respRateBpm,
                        sleep: AnalyticsEngine.Rest.composite(daily: day).map { $0 / 100 } ?? day.efficiency, skin: day.skinTempDevC,
                        hrvBase: hrvBase, restingBase: base.restingHR, breathBase: base.resp)
    }

    // MARK: - Sleep

    public enum SleepInput: CaseIterable, Sendable { case duration, efficiency, restorative, regularity }

    public struct SleepPart: Equatable, Sendable {
        public let input: SleepInput
        public let points: Int
        public let max: Int
    }

    /// The figures behind the four parts, for the lines under them. `regularity` is nil with too few nights.
    public struct Sleep: Equatable, Sendable {
        public let parts: [SleepPart]
        public let total: Int
        public let asleepMin: Double
        public let needMin: Double
        public let efficiency: Double
        public let restorativeMin: Double
        public let restorativeGoalMin: Double
        public let deepShort: Bool
        public let regularity: Double?
    }

    /// Sleep is a plain sum of four parts out of 50, 20, 20 and 10, so each part's points are its own.
    public static func sleep(shown: Double, day: DailyMetric) -> Sleep? {
        typealias R = AnalyticsEngine.Rest
        guard let asleep = day.totalSleepMin, asleep > 0,
              // Some imports store a percentage where the scorer expects a fraction; there is no honest split of that.
              let efficiency = day.efficiency, (0.0...1.0).contains(efficiency),
              let rebuilt = R.composite(daily: day), abs(rebuilt - shown) <= tolerance else { return nil }
        func clamp(_ v: Double) -> Double { Swift.min(100, Swift.max(0, v)) }
        let deep = day.deepMin ?? 0
        let restorative = deep + (day.remMin ?? 0)
        let need = Swift.max(6, day.sleepNeedMin ?? R.defaultNeedHours * 60)
        let deepFull = Swift.min(1, Swift.max(0, deep / asleep / R.deepShareTarget))
        let deepFactor = R.deepFloorFactor + (1 - R.deepFloorFactor) * deepFull
        let exact = [
            R.wDuration * Swift.min(100, asleep / need * 100),
            R.wEfficiency * clamp(efficiency * 100),
            R.wRestorative * Swift.min(100, restorative / asleep / R.restorativeTarget * 100) * deepFactor,
            R.wConsistency * clamp((day.sleepRegularity ?? R.neutralConsistency) * 100),
        ]
        let most = [R.wDuration, R.wEfficiency, R.wRestorative, R.wConsistency].map { Int(($0 * 100).rounded()) }
        let total = Int(shown.rounded())
        let points = wholeShares(exact, total: total)
        return Sleep(parts: SleepInput.allCases.enumerated().map { SleepPart(input: $1, points: points[$0], max: most[$0]) }, total: total,
                     asleepMin: asleep, needMin: need, efficiency: efficiency, restorativeMin: restorative,
                     restorativeGoalMin: asleep * R.restorativeTarget, deepShort: deepFull < 1, regularity: day.sleepRegularity)
    }

    // MARK: - Effort

    /// A stretch the load can be credited to, a workout. The first one that holds a reading takes it.
    public struct Span: Sendable {
        public let start: Int
        public let end: Int
        public init(start: Int, end: Int) { self.start = start; self.end = end }
    }

    /// The day's load, unscaled. `hours` is 24 pairs of (measured, estimated); `spans` follows the spans
    /// asked for; `rest` is everything outside them; `zones` is below zone 1, then zones 1 to 5.
    public struct Load: Sendable {
        public let hours: [(real: Double, guessed: Double)]
        public let hourSpan: [Int?]
        public let spans: [Double]
        public let rest: Double
        public let zones: [Double]
        public let zoneMinutes: [Double]
        public let estimated: Double
        public let total: Double
        public let score: Double
        /// The highest reading of the day, and when.
        public let peak: HRSample
        /// That reading was a short peak, left out of the load.
        public let peakBrief: Bool
    }

    /// On the 0 to 100 axis; about one point of the 0 to 21 one.
    private static let effortTolerance = 5.0

    public static func effort(shown: Double, hr: [HRSample], dayStart: Int, maxHR: Double?, restingHR: Double,
                              method: StrainScorer.Method, sex: String, spans: [Span], zones: HRZoneSet) -> Load? {
        // Today's Effort never drops, so the number shown can be a little above what the readings give now.
        guard let rebuilt = StrainScorer.strain(hr, maxHR: maxHR, restingHR: restingHR, method: method, sex: sex, bridgeGaps: true),
              rebuilt > 0, abs(rebuilt - shown) <= effortTolerance, let peak = hr.max(by: { $0.bpm < $1.bpm }) else { return nil }

        let reserve = (maxHR ?? Double(StrainScorer.defaultMaxHR())) - restingHR
        let b = sex.lowercased().hasPrefix("f") ? StrainScorer.banisterBWomen : StrainScorer.banisterBMen
        let floor = StrainScorer.banisterBaselineRatePerMinute(b: b)
        func rate(_ bpm: Double) -> Double {
            switch method {
            case .edwards: return Double(StrainScorer.zoneWeight(bpm, restingHR: restingHR, hrReserve: reserve))
            case .banister:
                let x = StrainScorer.pctHRR(bpm, restingHR: restingHR, hrReserve: reserve) / 100
                return Swift.max(0, x * StrainScorer.banisterScale * exp(b * x) - floor)
            }
        }

        let measured = Set(hr.map(\.ts))
        let filled = StrainScorer.effortReadings(hr, restingHR: restingHR, hrReserve: reserve)
        let minutes = StrainScorer.sampleDurationsMinutes(filled)
        var hours = [(real: Double, guessed: Double)](repeating: (0, 0), count: 24)
        var hourSpan = [[Double]](repeating: [Double](repeating: 0, count: spans.count), count: 24)
        var bySpan = [Double](repeating: 0, count: spans.count)
        var byZone = [Double](repeating: 0, count: 6)
        var zoneMinutes = [Double](repeating: 0, count: 6)
        var rest = 0.0, estimated = 0.0, total = 0.0
        for (i, s) in filled.enumerated() {
            let load = rate(Double(s.bpm)) * minutes[i]
            let zone = zones.zoneNumber(forBPM: Double(s.bpm))
            zoneMinutes[zone] += minutes[i]
            if load <= 0 { continue }
            let guess = !measured.contains(s.ts)
            let hour = Swift.min(23, Swift.max(0, (s.ts - dayStart) / 3600))
            if guess { hours[hour].guessed += load; estimated += load } else { hours[hour].real += load }
            byZone[zone] += load
            total += load
            if let span = spans.firstIndex(where: { s.ts >= $0.start && s.ts < $0.end }) {
                bySpan[span] += load
                hourSpan[hour][span] += load
            } else { rest += load }
        }
        if total <= 0 { return nil }
        // The hour belongs to a workout when most of its load came from one.
        let owner: [Int?] = hours.enumerated().map { h, v in
            guard let best = hourSpan[h].indices.max(by: { hourSpan[h][$0] < hourSpan[h][$1] }) else { return nil }
            return hourSpan[h][best] * 2 > v.real + v.guessed ? best : nil
        }
        return Load(hours: hours, hourSpan: owner, spans: bySpan, rest: rest, zones: byZone, zoneMinutes: zoneMinutes, estimated: estimated,
                    total: total, score: rebuilt, peak: peak, peakBrief: filled.contains { $0.ts == peak.ts && $0.bpm < peak.bpm })
    }

    /// Parts of a `load` as points of the number on screen, in steps of `unit` (0.1 on the 0 to 21 scale),
    /// adding up to `shown` as it is printed.
    public static func points(_ parts: [Double], load: Double, shown: Double, unit: Double) -> [Double] {
        if load <= 0 { return parts.map { _ in 0 } }
        return wholeShares(parts.map { $0 / load * shown / unit }, total: Int((shown / unit).rounded())).map { Double($0) * unit }
    }
}
