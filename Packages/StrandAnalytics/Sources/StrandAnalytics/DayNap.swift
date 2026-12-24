import Foundation
import WhoopProtocol

/// A stretch of the day that may have been a nap, in epoch seconds.
public struct NapCandidate: Codable, Equatable, Sendable {
    public let start: Int
    public let end: Int
    public let meanHr: Int?
    public init(start: Int, end: Int, meanHr: Int?) { self.start = start; self.end = end; self.meanHr = meanHr }
}

/// Finds a nap in the day so far: a stretch where the wrist barely moves while the heart settles near its
/// resting rate. Reading minute by minute, instead of only the longest quiet stretch, keeps a nap apart from
/// the desk or the sofa around it. A strap off the wrist is still too, so without heart rate there is no nap.
/// Twin of the Android DayNap.kt.
public enum DayNap {

    /// `sure` goes straight into the day; otherwise the person is asked.
    public struct Found: Equatable, Sendable {
        public let nap: NapCandidate
        public let sure: Bool
    }

    public static let minMinutes = 20
    public static let maxMinutes = 180

    /// Naps are looked for from 9:00 on: before that a quiet stretch is the end of the night.
    static let dayStartsHour = 9
    static let dayEndsHour = 21

    private static let stillG = 0.08
    private static let veryStillG = 0.04
    private static let sureAboveResting = 8.0
    private static let maybeAboveResting = 12.0

    /// Turning over or a short waking does not end a nap.
    private static let breakMinutes = 3

    private static func ofDay(_ ts: Int, _ offsetSec: Int) -> Int { (((ts + offsetSec) % 86_400) + 86_400) % 86_400 }

    /// Where today's search begins: 9:00, or an hour after waking up when that is later.
    public static func searchFrom(now: Int, offsetSec: Int, wokeAt: Int?) -> Int {
        max(now - ofDay(now, offsetSec) + dayStartsHour * 3_600, wokeAt.map { $0 + 3_600 } ?? 0)
    }

    /// True when `start` is a time of day a nap can begin.
    public static func inDaytime(_ start: Int, offsetSec: Int) -> Bool { (dayStartsHour..<dayEndsHour).contains(ofDay(start, offsetSec) / 3_600) }

    /// The latest finished nap in the window, or nil. One still going on at the last reading waits for the
    /// next sync, so it is never kept with half its length. `taken` are spans already told: sleep, workouts
    /// and naps the person refused.
    public static func find(gravity: [GravitySample], hr: [HRSample], restingHr: Int?, taken: [(start: Int, end: Int)] = []) -> Found? {
        guard gravity.count >= 2 else { return nil }
        let motion = WorkoutDetector.activitySeries(gravity)
        guard let firstTs = motion.first?.ts, let lastTs = motion.last?.ts else { return nil }
        let smooth = WorkoutDetector.smoothedIntensity(motion, windowS: 120)
        var moves: [Int: (sum: Double, n: Int)] = [:]
        for i in motion.indices {
            let m = motion[i].ts / 60
            let old = moves[m] ?? (0, 0)
            moves[m] = (old.sum + smooth[i], old.n + 1)
        }
        var beats: [Int: (sum: Double, n: Int)] = [:]
        for r in hr where (25...220).contains(r.bpm) {
            let old = beats[r.ts / 60] ?? (0, 0)
            beats[r.ts / 60] = (old.sum + Double(r.bpm), old.n + 1)
        }
        if beats.isEmpty { return nil }
        func still(_ m: Int) -> Double? { moves[m].map { $0.sum / Double($0.n) } }
        /// Five minutes around `m`, so one high reading does not split the nap.
        func heart(_ m: Int) -> Double? {
            var sum = 0.0
            var n = 0
            for k in (m - 2)...(m + 2) { if let b = beats[k] { sum += b.sum; n += b.n } }
            return n == 0 ? nil : sum / Double(n)
        }
        func asleep(_ m: Int) -> Bool {
            guard let g = still(m), let h = heart(m), g <= stillG else { return false }
            return restingHr.map { h <= Double($0) + maybeAboveResting } ?? true
        }

        let last = lastTs / 60
        var runs: [(from: Int, to: Int)] = []
        for m in (firstTs / 60)...last where asleep(m) {
            if let run = runs.last, m - run.to <= breakMinutes + 1 { runs[runs.count - 1].to = m } else { runs.append((m, m)) }
        }

        let sorted = gravity.sorted { $0.ts < $1.ts }
        for (a, b) in runs.reversed() {
            if last - b <= breakMinutes + 1 { continue }
            let minutes = b - a + 1
            if !(minMinutes...maxMinutes).contains(minutes) { continue }
            let end = (b + 1) * 60
            // The rest before the nap is still too: it starts where the sleep does.
            let start = SleepOnset.find(start: a * 60, end: end, gravity: sorted, hr: hr, keep: 0)
            if end - start < minMinutes * 60 { continue }
            let asleepFrom = start / 60
            if taken.contains(where: { start < $0.end && $0.start < end }) { continue }
            let inside = (asleepFrom...b).compactMap { beats[$0] }
            if inside.count < (b - asleepFrom + 1) / 2 { continue }
            let mean = inside.reduce(0) { $0 + $1.sum } / Double(inside.reduce(0) { $0 + $1.n })
            let moved = (asleepFrom...b).compactMap(still)
            let quiet = moved.reduce(0, +) / Double(max(1, moved.count))
            let sure = restingHr.map { mean <= Double($0) + sureAboveResting && quiet <= veryStillG } ?? false
            return Found(nap: NapCandidate(start: start, end: end, meanHr: Int(mean)), sure: sure)
        }
        return nil
    }
}
