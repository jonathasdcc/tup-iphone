import Foundation
import WhoopProtocol

/// The moment someone fell asleep, inside a stretch that is already known to hold sleep.
///
/// Lying still is not sleeping: the still stretch begins when a person settles down, a quarter of an hour
/// before sleep on average. Sleep begins at the first minute from which the wrist stays calm AND the pulse has
/// already come down to where it stays afterwards. Checked against 31 nights scored in a sleep laboratory
/// (sleep-accel, Walch 2019): the start was 17 minutes early on average, and is within 4 with this rule.
///
/// Silence in the recording is skipped, never read as movement or as calm. Twin of Android's `SleepOnset`.
enum SleepOnset {
    private static let minute = 60
    private static let calmMinutes = 15
    /// A minute with a larger share of moving seconds than this is a minute awake.
    private static let movingShare = 0.16
    private static let minCalmSeen = 3
    private static let minReadings = 6

    /// The pulse of the next half hour, and of the hour that follows falling asleep.
    private static let soon = 5..<30
    private static let soonRise = 1.0
    private static let later = 20..<90
    private static let laterRise = 5.0

    /// Nobody is given more than this lying awake; past it the first guess stands.
    private static let maxWait = 180

    /// When sleep began in `start...end`, or `start` when it cannot be told. At least `keep` seconds are left.
    static func find(start: Int, end: Int, gravity: [GravitySample], hr: [HRSample], keep: Int) -> Int {
        let first = floorDiv(start, minute)
        let minutes = min(floorDiv(end, minute), first + maxWait + later.upperBound) - first
        let latest = min((end - keep) / minute - first, maxWait, minutes - later.lowerBound)
        if latest <= 0 { return start }

        let moving = moving(gravity, first, minutes)
        let pulse = pulse(hr, first, minutes)
        func ahead(_ m: Int, _ span: Range<Int>) -> Double? {
            let from = m + span.lowerBound, to = min(m + span.upperBound, minutes)
            if from >= to { return nil }
            let seen = (from..<to).compactMap { pulse[$0] }
            return seen.isEmpty ? nil : HRVAnalyzer.median(seen)
        }

        for m in 0...latest where moving[m] != nil {
            let next = (m..<min(m + calmMinutes, minutes)).compactMap { moving[$0] }
            if next.count < minCalmSeen || next.contains(where: { $0 > movingShare }) { continue }
            if let now = pulse[m] {
                if let near = ahead(m, soon), now > near + soonRise { continue }
                if let settled = ahead(m, later), now > settled + laterRise { continue }
            }
            return max(start, (first + m) * minute)
        }
        return start
    }

    private static func floorDiv(_ a: Int, _ b: Int) -> Int { Int((Double(a) / Double(b)).rounded(.down)) }

    /// Share of the readings of each minute in which the wrist moved; nil where nothing was recorded.
    private static func moving(_ gravity: [GravitySample], _ first: Int, _ minutes: Int) -> [Double?] {
        var seen = [Int](repeating: 0, count: minutes), moved = seen
        for (p, g) in zip(gravity, gravity.dropFirst()) {
            let m = floorDiv(g.ts, minute) - first
            // Across a silence the wrist has turned at some moment, not in this second.
            if m < 0 || m >= minutes || g.ts - p.ts > minute { continue }
            let (dx, dy, dz) = (g.x - p.x, g.y - p.y, g.z - p.z)
            seen[m] += 1
            if (dx * dx + dy * dy + dz * dz).squareRoot() >= SleepStager.gravityStillThresholdG { moved[m] += 1 }
        }
        return (0..<minutes).map { seen[$0] < minReadings ? nil : Double(moved[$0]) / Double(seen[$0]) }
    }

    /// The pulse of each minute, as the median of the five around it.
    private static func pulse(_ hr: [HRSample], _ first: Int, _ minutes: Int) -> [Double?] {
        var readings: [Int: [Double]] = [:]
        for h in hr where (25...220).contains(h.bpm) {
            let m = floorDiv(h.ts, minute) - first
            if m >= -2 && m <= minutes + 2 { readings[m, default: []].append(Double(h.bpm)) }
        }
        let each = readings.mapValues { HRVAnalyzer.median($0) }
        return (0..<minutes).map { m in
            let near = (m - 2...m + 2).compactMap { each[$0] }
            return near.isEmpty ? nil : HRVAnalyzer.median(near)
        }
    }
}
