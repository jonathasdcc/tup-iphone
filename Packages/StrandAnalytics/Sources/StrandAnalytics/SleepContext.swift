import Foundation
import WhoopStore

/// What one night's Rest is measured against: how much sleep this person needs and how regular they have been
/// (Tup). Read from the `windowDays` days BEFORE the night, so a stored Rest never moves when later nights
/// arrive. Twin of the Kotlin `SleepContext`.
public enum SleepContext {

    public static let windowDays = 28

    /// Fewer nights than this and regularity stays unknown (the neutral half credit).
    public static let minNights = 5

    /// Minutes of night-to-night spread that empty the timing half; the Sleep tab's own scale.
    public static let timingSpreadMin = 120.0

    /// A main night: `midSec` is the middle of the sleep in local seconds of the day, `hours` time asleep.
    public struct Night: Equatable, Sendable {
        public let day: String
        public let midSec: Int
        public let hours: Double
        public init(day: String, midSec: Int, hours: Double) {
            self.day = day
            self.midSec = midSec
            self.hours = hours
        }
    }

    public struct Context: Equatable, Sendable {
        public let needHours: Double
        public let regularity: Double?
    }

    public static func forDay(_ day: String, nights: [Night], age: Int?) -> Context {
        let from = Baselines.cutoffKey(todayKey: day, carryDays: windowDays)
        let before = nights.filter { $0.day >= from && $0.day < day }
        return Context(
            needHours: AnalyticsEngine.Rest.personalizedNeedHours(nightlyHours: before.map(\.hours), age: age),
            regularity: regularity(before))
    }

    /// Half from sleeping at the same time, half from sleeping the same amount; nil with too few nights.
    public static func regularity(_ nights: [Night]) -> Double? {
        guard nights.count >= minNights,
              let amount = VitalityEngine.sleepConsistency(nightlyHours: nights.map(\.hours)) else { return nil }
        let timing = min(max(1.0 - midSpreadMin(nights) / timingSpreadMin, 0.0), 1.0)
        return (amount + timing) / 2.0
    }

    /// Standard deviation of the mid-sleep time in minutes, around the clock so midnight is not a jump.
    private static func midSpreadMin(_ nights: [Night]) -> Double {
        let turn = 2.0 * Double.pi
        let angles = nights.map { Double($0.midSec) / 86_400.0 * turn }
        var sines = 0.0
        var cosines = 0.0
        for a in angles {
            sines += sin(a)
            cosines += cos(a)
        }
        let center = atan2(sines, cosines)
        var squares = 0.0
        for a in angles {
            let off = abs(a - center).truncatingRemainder(dividingBy: turn)
            let d = min(off, turn - off)
            squares += d * d
        }
        return (squares / Double(angles.count)).squareRoot() / turn * 1_440.0
    }

    /// The longest block ending on each local day; naps drop out.
    public static func nights(_ sessions: [CachedSleepSession], offsetSec: Int) -> [Night] {
        var mainByDay: [String: CachedSleepSession] = [:]
        for s in sessions where s.endTs > s.effectiveStartTs {
            let day = AnalyticsEngine.dayString(s.endTs, offsetSec: offsetSec)
            if let kept = mainByDay[day], kept.endTs - kept.effectiveStartTs >= s.endTs - s.effectiveStartTs { continue }
            mainByDay[day] = s
        }
        return mainByDay.map { day, main -> Night in
            let span = main.endTs - main.effectiveStartTs
            var efficiency = 0.9
            if let e = main.efficiency, e > 0, e <= 1 { efficiency = e }
            let mid = (main.effectiveStartTs + span / 2 + offsetSec) % 86_400
            return Night(day: day, midSec: mid < 0 ? mid + 86_400 : mid, hours: Double(span) / 3_600.0 * efficiency)
        }.sorted { $0.day < $1.day }
    }
}
