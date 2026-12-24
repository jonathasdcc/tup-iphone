import Foundation
import WhoopStore

/// The four signs of the Health page, each against the person's own nights: where the last one landed, and from
/// which number on it stops being good. Heart variation only worries when it falls and the resting heart rate
/// only when it rises; breathing and skin temperature worry both ways.
///
/// Nothing is judged before `Baselines.minNightsTrust` nights. The limits are rounded outward to the figure on
/// screen and the figure is judged as shown, so "below 52" on the page always means what it says.
/// Twin of the Kotlin `HealthSigns`. A Swift row does not carry who measured it, so the callers hand over
/// `own`: the days this app worked out itself.
public enum HealthSigns {

    public enum Sign: String, CaseIterable, Sendable {
        case hrv, resting = "rhr", breath = "resp", skin
        var decimals: Int { self == .hrv || self == .resting ? 0 : 1 }
        var low: Bool { self != .resting }
        var high: Bool { self != .hrv }
    }

    public enum Level: Int, Sendable { case normal, watch, far }

    /// One sign on one night. `low` and `high` are where it leaves the usual; nil on a side that does not
    /// matter, and both nil (with `level`) while the usual is still being learned. `at` is the place on the
    /// bar, 0 to 1: the usual fills the middle, and the two steps outside it take an eighth each.
    public struct Reading: Equatable, Sendable {
        public let sign: Sign
        public let day: String
        public let value: Double
        public let usual: Double?
        public let low: Double?
        public let high: Double?
        public let level: Level?
        public let at: Double
        public let nights: Int
        public var above: Bool { usual.map { value > $0 } ?? false }
    }

    private static let watch = VitalBands.sigmaK
    private static let far = 3.0

    /// Skin temperature is stored either as degrees or as the difference from the usual; both are read as the difference.
    private static func raw(_ sign: Sign, _ d: DailyMetric) -> Double? {
        switch sign {
        case .hrv: return d.avgHrv
        case .resting: return d.restingHr.map(Double.init)
        case .breath: return d.respRateBpm
        case .skin: return d.skinTempDevC
        }
    }

    private static func scale(_ decimals: Int) -> Double { pow(10.0, Double(decimals)) }
    private static func round(_ v: Double, _ decimals: Int) -> Double { let s = scale(decimals); return (v * s + 0.5).rounded(.down) / s }
    private static func down(_ v: Double, _ decimals: Int) -> Double { let s = scale(decimals); return (v * s + 1e-6).rounded(.down) / s }
    private static func up(_ v: Double, _ decimals: Int) -> Double { let s = scale(decimals); return (v * s - 1e-6).rounded(.up) / s }

    /// `sign` on `row`, against the nights before it. Nil when that night did not bring it.
    public static func on(_ sign: Sign, row: DailyMetric, days: [DailyMetric], own: Set<String>) -> Reading? {
        let before = days.filter { $0.day < row.day }
        guard let found = raw(sign, row) else {
            // The first nights have a temperature but no difference yet.
            guard sign == .skin, let warmth = row.skinTempC else { return nil }
            return Reading(sign: sign, day: row.day, value: warmth, usual: nil, low: nil, high: nil, level: nil, at: 0.5,
                           nights: before.filter { $0.skinTempC != nil }.count)
        }
        let mine = own.contains(row.day)
        let absolute = sign == .skin && VitalBands.isAbsoluteSkinTemp(found)
        var rows: [(day: String, value: Double?)] = before.filter { own.contains($0.day) == mine }.map { ($0.day, raw(sign, $0)) }
        rows.append((row.day, nil))
        let series = Array(VitalBands.calendarSeries(rows).dropLast())
        let history = sign == .skin ? VitalBands.skinTempHistory(matching: found, in: series) : series
        // Nights another app measured only lend their spread; the usual comes from nights measured alike.
        let lent: [Double] = sign == .skin ? [] :
            before.filter { own.contains($0.day) != mine }.suffix(Baselines.steadyWindowDays).compactMap { raw(sign, $0) }
        let cfg: MetricCfg
        switch sign {
        case .hrv: cfg = Baselines.hrvCfg
        case .resting: cfg = Baselines.restingHRCfg
        case .breath: cfg = Baselines.respCfg
        case .skin: cfg = absolute ? (Baselines.metricCfg["skin_temp"] ?? VitalBands.skinTempDeviationCfg) : VitalBands.skinTempDeviationCfg
        }
        let state = Baselines.steady(Array(history.suffix(Baselines.steadyWindowDays)), cfg: cfg, lent: lent)
        let places = sign.decimals
        guard state.trusted else {
            return Reading(sign: sign, day: row.day, value: round(found, places), usual: nil, low: nil, high: nil, level: nil, at: 0.5, nights: state.nValid)
        }
        let base = sign == .skin ? 0.0 : state.baseline
        let value = round(absolute ? found - state.baseline : found, places)
        let sigma = Baselines.sigma(state)
        let low = down(base - watch * sigma, places)
        let high = up(base + watch * sigma, places)
        let farLow = down(base - far * sigma, places)
        let farHigh = up(base + far * sigma, places)
        let level: Level
        if (sign.low && value < farLow) || (sign.high && value > farHigh) { level = .far }
        else if (sign.low && value < low) || (sign.high && value > high) { level = .watch }
        else { level = .normal }
        return Reading(sign: sign, day: row.day, value: value, usual: round(base, places), low: sign.low ? low : nil, high: sign.high ? high : nil,
                       level: level, at: place(value, base, low, high, farLow, farHigh, sigma), nights: state.nValid)
    }

    private static func place(_ v: Double, _ base: Double, _ low: Double, _ high: Double, _ farLow: Double, _ farHigh: Double, _ sigma: Double) -> Double {
        let steps: Double
        if v < farLow { steps = -far - (farLow - v) / sigma }
        else if v < low { steps = -watch - (low - v) / (low - farLow) }
        else if v > farHigh { steps = far + (v - farHigh) / sigma }
        else if v > high { steps = watch + (v - high) / (farHigh - high) }
        else if v < base { steps = -watch * (base - v) / (base - low) }
        else if v > base { steps = watch * (v - base) / (high - base) }
        else { steps = 0 }
        return min(0.97, max(0.03, (steps + 4) / 8))
    }

    /// Each sign on the newest night that brought it, at most a week old.
    public static func latest(days: [DailyMetric], today: String, own: Set<String>) -> [Reading] {
        Sign.allCases.compactMap { sign in
            let rows = days.filter { $0.day <= today && (raw(sign, $0) != nil || (sign == .skin && $0.skinTempC != nil)) }
                .sorted { $0.day < $1.day }.map { (day: $0.day, value: $0) }
            guard let row = Baselines.freshestCarried(rows, todayKey: today)?.value else { return nil }
            return on(sign, row: row, days: days, own: own)
        }
    }

    /// The signs of one night only.
    public static func night(_ row: DailyMetric?, days: [DailyMetric], own: Set<String>) -> [Reading] {
        guard let row else { return [] }
        return Sign.allCases.compactMap { on($0, row: row, days: days, own: own) }
    }

    /// The last `count` nights of `sign` that have a figure, oldest first, each judged as it was then.
    public static func past(_ sign: Sign, days: [DailyMetric], until: String, own: Set<String>, count: Int = 14) -> [Reading] {
        guard let from = shift(until, by: -(count - 1)) else { return [] }
        return days.filter { $0.day >= from && $0.day <= until && raw(sign, $0) != nil }.sorted { $0.day < $1.day }
            .compactMap { on(sign, row: $0, days: days, own: own) }
    }

    static func shift(_ day: String, by: Int) -> String? {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = TimeZone(identifier: "UTC") ?? .current
        let p = day.split(separator: "-").compactMap { Int($0) }
        guard p.count == 3, let d = cal.date(from: DateComponents(year: p[0], month: p[1], day: p[2])),
              let e = cal.date(byAdding: .day, value: by, to: d) else { return nil }
        let c = cal.dateComponents([.year, .month, .day], from: e)
        return String(format: "%04d-%02d-%02d", c.year ?? 0, c.month ?? 0, c.day ?? 0)
    }

    // MARK: - What may have weighed

    public enum Cause: Sendable { case sleep, effort, alcohol, lateMeal, stress }

    /// `value` is minutes asleep or Effort on its stored scale of 0 to 100. An answer has none.
    public struct Why: Equatable, Sendable {
        public let cause: Cause
        public let good: Bool
        public let value: Double?
    }

    private static let sleptWell = 420.0
    private static let sleptLittle = 360.0
    private static let lightDay = 48.0
    private static let hardDay = 66.0

    /// Journal keys of the morning questions, in the order asked. They are data and never translated.
    public static let questions = [
        "Did you eat close to bedtime?", "Did you drink any alcohol?", "Did you have caffeine late in the day?",
        "Did you view a screen in bed?", "Did you feel stressed?",
    ]

    /// What the app knows about the night of `day` that usually moves these signs: time asleep, the Effort of the
    /// day before and the answers of that morning (`answers`, by question). It says what happened, not that it
    /// was the cause. A figure in between says nothing and is left out.
    public static func reasons(day: String, days: [DailyMetric], answers: [String: Bool]) -> [Why] {
        var out: [Why] = []
        if let slept = days.last(where: { $0.day == day })?.totalSleepMin, slept >= sleptWell || slept < sleptLittle {
            out.append(Why(cause: .sleep, good: slept >= sleptWell, value: slept))
        }
        let eve = shift(day, by: -1)
        if let strain = days.last(where: { $0.day == eve })?.strain, strain >= hardDay || strain < lightDay {
            out.append(Why(cause: .effort, good: strain < lightDay, value: strain))
        }
        if let drank = answers[questions[1]] { out.append(Why(cause: .alcohol, good: !drank, value: nil)) }
        if answers[questions[0]] == true { out.append(Why(cause: .lateMeal, good: false, value: nil)) }
        if answers[questions[4]] == true { out.append(Why(cause: .stress, good: false, value: nil)) }
        return out
    }
}
