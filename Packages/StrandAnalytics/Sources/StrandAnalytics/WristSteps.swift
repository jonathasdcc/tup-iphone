import Foundation
import WhoopProtocol

/// Steps from a WHOOP 4.0's own stored history, with no phone involved.
///
/// The strap keeps one gravity vector and one motion magnitude per second, too slow to see each footfall.
/// What walking does leave is a shape no other movement has: strong, STEADY motion while the wrist's
/// orientation barely changes. Handling objects moves the orientation as much as it moves the arm; a car
/// shakes weakly. `WristStepModel` learned that shape and answers steps per minute.
///
/// Measured against wrist recordings of 99 people held out of training (one day each): the typical day was
/// off by 20-28 %. Without the motion magnitude (days synced before it was read, or v25 records) it was
/// 35-43 %. Fast running is undercounted by about 20 %, and cycling can count as walking.
///
/// The Kotlin twin is WristSteps.kt: same features, same model, same numbers.
public enum WristSteps {
    private static let minSeconds = 30
    /// A still or gravity-only day is judged against the whole day, so it needs most of a waking day.
    private static let minGravityMinutes = 480
    private static let minWearSeconds = 200
    private static let minCheckMinutes = 60
    private static let minCorrelation = 0.3
    private static let phoneScale = 0.6...1.6
    /// Plausible hand-set scales. Anything above was saved for the old motion-volume estimate.
    public static let manualScale = 0.3...3.0

    private struct Minute {
        let index: Int
        let spread: Double
        let motion: [Double]?
        let gravityMean: Double
        let gravityStd: Double
        let motionMean: Double

        init(index: Int, gravity: [Double], spread: Double, motion: [Double]?) {
            self.index = index
            self.spread = spread
            self.motion = motion
            gravityMean = WristSteps.mean(gravity)
            gravityStd = WristSteps.std(gravity, gravityMean)
            motionMean = motion.map(WristSteps.mean) ?? .nan
        }
    }

    /// How this strap's signals behave: roughness of the motion field, and orientation change per motion.
    private struct Wear { let roughness: Double; let ratio: Double }

    /// Steps in the whole span, or nil when there is not enough to say.
    public static func estimate(_ samples: [GravitySample]) -> Double? {
        let steps = byMinute(samples)
        return steps.isEmpty ? nil : steps.values.reduce(0, +)
    }

    /// Steps for each epoch minute that could be judged. `samples` in time order.
    public static func byMinute(_ samples: [GravitySample]) -> [Int: Double] {
        let all = minutes(samples)
        if all.isEmpty { return [:] }
        var out: [Int: Double] = [:]
        let withMotion = all.filter { $0.motion != nil }
        let motionUsable = !withMotion.isEmpty && followsWrist(withMotion)
        if motionUsable { scoreWithMotion(withMotion, wear(samples), &out) }
        if all.count >= minGravityMinutes && (!motionUsable || withMotion.count < all.count) {
            scoreGravityOnly(all, &out)
        }
        return out
    }

    /// The factor applied to the strap's own count. 1 unless the person set one, or the phone counted steps
    /// on at least `StepsEstimateEngine.minCalibrationDays` of the same days.
    public static func scale(_ points: [StepsEstimateEngine.CalibrationPoint], manual: Double?) -> StepsEstimateEngine.Calibration {
        let byHand = manual.flatMap { manualScale.contains($0) ? $0 : nil }
        guard let fit = StepsEstimateEngine.calibrate(points, manualOverride: byHand) else {
            return StepsEstimateEngine.Calibration(coefficient: 1, sampleDays: 0, confidence: 0.5, manual: false)
        }
        if fit.manual { return fit }
        let held = min(max(fit.coefficient, phoneScale.lowerBound), phoneScale.upperBound)
        return StepsEstimateEngine.Calibration(coefficient: held, sampleDays: fit.sampleDays, confidence: fit.confidence, manual: false)
    }

    // MARK: - Scoring

    private static func scoreWithMotion(_ minutes: [Minute], _ wear: Wear, _ out: inout [Int: Double]) {
        let motion = minutes.map(\.motionMean)
        let gravity = minutes.map { $0.gravityMean - wear.ratio }
        for (i, m) in minutes.enumerated() {
            let values = m.motion ?? []
            let x: [Double] = [
                motion[i], std(values, m.motionMean), percentile(values.sorted(), 0.2),
                gravity[i], m.gravityStd, m.spread,
                around(minutes, motion, i, 1), around(minutes, gravity, i, 1), around(minutes, motion, i, 10),
                wear.roughness, wear.ratio,
            ]
            out[m.index] = withMotionTrees.predict(x)
        }
    }

    private static func scoreGravityOnly(_ minutes: [Minute], _ out: inout [Int: Double]) {
        let level = percentile(minutes.map(\.gravityMean).sorted(), 0.75)
        let gravity = minutes.map { $0.gravityMean - level }
        for (i, m) in minutes.enumerated() where out[m.index] == nil {
            let x: [Double] = [
                gravity[i], m.gravityStd, m.spread - level,
                around(minutes, gravity, i, 1), around(minutes, gravity, i, 10),
            ]
            out[m.index] = gravityOnlyTrees.predict(x)
        }
    }

    // MARK: - Reading the samples

    private static func minuteOf(_ ts: Int) -> Int { Int((Double(ts) / 60).rounded(.down)) }

    private static func minutes(_ samples: [GravitySample]) -> [Minute] {
        var out: [Minute] = []
        var from = 0
        while from < samples.count {
            let index = minuteOf(samples[from].ts)
            var to = from
            while to < samples.count && minuteOf(samples[to].ts) == index { to += 1 }
            if let m = minute(samples, index, from, to) { out.append(m) }
            from = to
        }
        return out
    }

    private static func minute(_ s: [GravitySample], _ index: Int, _ from: Int, _ to: Int) -> Minute? {
        if to - from < minSeconds { return nil }
        var deltas: [Double] = []
        for i in from..<to where i > 0 && s[i].ts - s[i - 1].ts == 1 { deltas.append(log(turn(s[i - 1], s[i]) + 0.003)) }
        if deltas.count < minSeconds { return nil }
        let rows = s[from..<to]
        let xs = rows.map(\.x), ys = rows.map(\.y), zs = rows.map(\.z)
        let spread = std(xs, mean(xs)) + std(ys, mean(ys)) + std(zs, mean(zs))
        let motion = rows.compactMap(\.dynAccel)
        let logged: [Double]? = motion.count >= minSeconds ? motion.map { log($0 + 0.005) } : nil
        return Minute(index: index, gravity: deltas, spread: log(spread + 0.003), motion: logged)
    }

    private static func wear(_ s: [GravitySample]) -> Wear {
        var rough: [Double] = [], turns: [Double] = [], motions: [Double] = []
        for i in s.indices.dropFirst() {
            guard let now = s[i].dynAccel, s[i].ts - s[i - 1].ts == 1 else { continue }
            if let before = s[i - 1].dynAccel, now > 0.03, before > 0.03 { rough.append(abs(log(now + 0.005) - log(before + 0.005))) }
            if now > 0.03 && now < 0.15 { turns.append(turn(s[i - 1], s[i])); motions.append(now) }
        }
        let turnMedian = StepsEstimateEngine.median(turns)
        let ratio = turns.count >= minWearSeconds && turnMedian > 0 ? log(turnMedian / StepsEstimateEngine.median(motions)) : 0
        return Wear(roughness: rough.count >= minWearSeconds ? StepsEstimateEngine.median(rough) : 0.45, ratio: ratio)
    }

    /// The motion magnitude's place in a 4.0 record was inferred, not documented, so it has to earn its use:
    /// minute by minute it must rise and fall with the orientation signal we already trust. In the training
    /// recordings the correlation never fell below 0.87 over a day, or 0.35 over three hours.
    private static func followsWrist(_ minutes: [Minute]) -> Bool {
        if minutes.count < minCheckMinutes { return true }
        let a = minutes.map(\.motionMean), b = minutes.map(\.gravityMean)
        let ma = mean(a), mb = mean(b)
        var ab = 0.0, aa = 0.0, bb = 0.0
        for i in a.indices {
            let da = a[i] - ma, db = b[i] - mb
            ab += da * db; aa += da * da; bb += db * db
        }
        // A strap lying on a table is flat in both. There is nothing to contradict, and nothing to count.
        if aa < 1e-6 || bb < 1e-6 { return true }
        return ab / (aa * bb).squareRoot() >= minCorrelation
    }

    /// Mean of `values` over the minutes within `reach` of minute `i`, skipping any that are missing.
    private static func around(_ minutes: [Minute], _ values: [Double], _ i: Int, _ reach: Int) -> Double {
        var sum = 0.0, n = 0
        var j = i
        while j >= 0 && minutes[i].index - minutes[j].index <= reach { sum += values[j]; n += 1; j -= 1 }
        j = i + 1
        while j < minutes.count && minutes[j].index - minutes[i].index <= reach { sum += values[j]; n += 1; j += 1 }
        return sum / Double(n)
    }

    private static func turn(_ a: GravitySample, _ b: GravitySample) -> Double {
        let x = a.x - b.x, y = a.y - b.y, z = a.z - b.z
        return (x * x + y * y + z * z).squareRoot()
    }

    private static func mean(_ v: [Double]) -> Double { v.reduce(0, +) / Double(v.count) }

    private static func std(_ v: [Double], _ mean: Double) -> Double {
        (v.reduce(0) { $0 + ($1 - mean) * ($1 - mean) } / Double(v.count)).squareRoot()
    }

    private static func percentile(_ sorted: [Double], _ q: Double) -> Double {
        let at = q * Double(sorted.count - 1), low = Int(at)
        let high = min(low + 1, sorted.count - 1)
        return sorted[low] + (at - Double(low)) * (sorted[high] - sorted[low])
    }

    // MARK: - The model

    private struct Trees: Sendable {
        private let base: Double
        private let trees: [[[Double]]]

        init(_ base: Double, _ encoded: [String]) {
            self.base = base
            trees = encoded.map { tree in
                tree.split(separator: ";").map { node in node.split(separator: ",").map { Double($0) ?? 0 } }
            }
        }

        func predict(_ x: [Double]) -> Double {
            var sum = base
            for nodes in trees {
                var at = 0
                while nodes[at].count == 4 {
                    let node = nodes[at]
                    at = Int(x[Int(node[0])] <= node[1] ? node[2] : node[3])
                }
                sum += nodes[at][0]
            }
            return max(sum, 0)
        }
    }

    private static let withMotionTrees = Trees(WristStepModel.withMotionBase, WristStepModel.withMotion)
    private static let gravityOnlyTrees = Trees(WristStepModel.gravityOnlyBase, WristStepModel.gravityOnly)
}
