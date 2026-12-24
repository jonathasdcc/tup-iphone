import Foundation
import WhoopProtocol

/// Decides whether a stretch `AutoWorkoutDetector` found is worth a question on the home page.
///
/// That detector only asks for a heart rate 30 above resting. With a resting rate of 55 that is 85: walking
/// around the house or a meal passes. It also joins short readings across the time in between, so three brief
/// ones can look like half an hour. Asking has a cost, so a question needs an effort, measured, with movement.
/// Twin of Android's `WorkoutAsk`.
public enum WorkoutAsk {
    /// Share of the reserve (resting to maximum) the stretch must hold on average: where moderate exercise begins.
    public static let minReserve = 0.40
    /// Share of the stretch's minutes that must have a reading.
    public static let minCoverage = 0.70
    /// Share of the stretch's minutes in which the wrist must move.
    public static let minMoving = 0.50
    /// A stretch that reached this close to now may still be going on, so the question waits.
    public static let settledAfter = 10 * 60

    public static func worthAsking(_ found: DetectedWorkout, hr: [HRSample], gravity: [GravitySample],
                                   restingHr: Int?, maxHr: Int, now: Int) -> Bool {
        if now - found.endSec < settledAfter { return false }
        let span = found.startSec...found.endSec
        let minutes = Double(max(1, (found.endSec - found.startSec) / 60))
        func means(_ values: [(ts: Int, value: Double)]) -> [Double] {
            Dictionary(grouping: values) { ($0.ts - found.startSec) / 60 }
                .values.map { m in m.reduce(0) { $0 + $1.value } / Double(m.count) }
        }

        // One value a minute, so a stretch read every second does not outweigh the rest.
        let beats = means(hr.filter { span.contains($0.ts) && (25...230).contains($0.bpm) }.map { ($0.ts, Double($0.bpm)) })
        if Double(beats.count) / minutes < minCoverage { return false }
        let resting = restingHr ?? AutoWorkoutDetector.defaultRestingHR
        let mean = beats.reduce(0, +) / Double(beats.count)
        if maxHr <= resting || (mean - Double(resting)) / Double(maxHr - resting) < minReserve { return false }

        // The heart also rises sitting down: stress, heat, coffee, fever. Without movement there is no question.
        let motion = AutoWorkoutDetector.motionPoints(gravity.filter { span.contains($0.ts) })
        let moving = means(motion.map { ($0.ts, $0.intensity) }).filter { $0 >= AutoWorkoutDetector.motionConfirmMean }.count
        return Double(moving) / minutes >= minMoving
    }
}
