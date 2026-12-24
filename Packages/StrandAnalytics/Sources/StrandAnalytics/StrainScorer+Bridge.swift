import Foundation
import WhoopProtocol

// What a whole day's Effort is worked out from (Tup): silences filled, short peaks left out.
// Twin of the same functions in the Kotlin `StrainScorer`.
extension StrainScorer {

    /// The longest silence `bridged` joins. Past it the day really has a hole, and nothing is assumed.
    public static let maxBridgeSeconds = 3 * 3600

    /// Readings this close to a silence are averaged into the end it is joined from.
    private static let bridgeEdgeSeconds = 60

    /// Past this, the two ends say little about the middle; the usual level of the day has a say too.
    private static let longSilenceSeconds = 30 * 60

    private static var bridgeRange: ClosedRange<Int> { (Int(maxSampleGapMin * 60) + 1)...maxBridgeSeconds }

    /// `hr` with every silence longer than `maxSampleGapMin` and up to `maxBridgeSeconds` filled with one
    /// estimated reading a minute, at the CALMER of its two ends. Only between two real readings: never
    /// before the first, never after the last. Nothing here is stored.
    public static func bridged(_ hr: [HRSample]) -> [HRSample] {
        let range = bridgeRange
        guard hr.count >= 2, (1..<hr.count).contains(where: { range.contains(hr[$0].ts - hr[$0 - 1].ts) }) else { return hr }
        let usual = percentile(hr.map { Double($0.bpm) }.sorted(), 50.0)
        var out: [HRSample] = []
        out.reserveCapacity(hr.count + 256)
        for i in hr.indices {
            if i > 0, range.contains(hr[i].ts - hr[i - 1].ts) {
                let a = hr[i - 1]
                let b = hr[i]
                var level = min(edgeMean(hr, from: i - 1, step: -1), edgeMean(hr, from: i, step: 1))
                if b.ts - a.ts > longSilenceSeconds { level = min(level, usual) }
                let bpm = Int(level.rounded())
                // The last reading lasts as long as the one before it did, not up to the next minute.
                let lasted = i > 1 ? a.ts - hr[i - 2].ts : 1
                var ts = a.ts + min(max(lasted, 1), 60)
                while ts < b.ts {
                    out.append(HRSample(ts: ts, bpm: bpm))
                    ts += 60
                }
            }
            out.append(hr[i])
        }
        return out
    }

    private static func edgeMean(_ hr: [HRSample], from: Int, step: Int) -> Double {
        var i = from
        var sum = 0
        var n = 0
        while hr.indices.contains(i), abs(hr[i].ts - hr[from].ts) <= bridgeEdgeSeconds {
            sum += hr[i].bpm
            n += 1
            i += step
        }
        return Double(sum) / Double(n)
    }

    /// Half the span `withoutBriefPeaks` looks at: a peak has to last about this long to be work.
    public static let briefPeakMinutes = 5
    private static let peakSlotSeconds = 30
    private static let briefPeakMarginBpm = 10.0
    private static let briefPeakMaxHRR = 0.40

    /// `hr` with the short peaks of a calm stretch brought down to the level around them: an alarm, a fright
    /// or getting up quickly lifts the heart for a moment and is not effort. Exercise that lasts is untouched
    /// from its first minute, and where the level around is already above `briefPeakMaxHRR` of the reserve the
    /// peaks of intervals and sprints stay. Only for a whole day, never for a workout scored on its own.
    public static func withoutBriefPeaks(_ hr: [HRSample], restingHR: Double, hrReserve: Double) -> [HRSample] {
        let busy = restingHR + briefPeakMaxHRR * hrReserve
        let window = briefPeakMinutes * 120 / peakSlotSeconds + 1
        func slotKey(_ ts: Int) -> Int { Int((Double(ts) / Double(peakSlotSeconds)).rounded(.down)) }
        // Half-minute means, so live readings a second apart weigh the same as sparse ones.
        var slots: [Double] = []
        var slotOf = [Int](repeating: 0, count: hr.count)
        var i = 0
        while i < hr.count {
            let key = slotKey(hr[i].ts)
            let first = i
            var sum = 0
            while i < hr.count, slotKey(hr[i].ts) == key {
                slotOf[i] = slots.count
                sum += hr[i].bpm
                i += 1
            }
            slots.append(Double(sum) / Double(i - first))
        }
        if slots.count < window { return hr }
        // At the ends the window stays whole and leans inwards, so a peak seen just now is not work yet.
        let level = slots.indices.map { s -> Double in
            let from = min(max(s - window / 2, 0), slots.count - window)
            return slots[from..<(from + window)].sorted()[window / 2]
        }
        return hr.indices.map { n -> HRSample in
            let l = level[slotOf[n]]
            guard l < busy, Double(hr[n].bpm) > l + briefPeakMarginBpm else { return hr[n] }
            return HRSample(ts: hr[n].ts, bpm: Int(l.rounded()))
        }
    }

    /// What a day's Effort is worked out from: silences filled, short peaks left out.
    public static func effortReadings(_ hr: [HRSample], restingHR: Double, hrReserve: Double) -> [HRSample] {
        withoutBriefPeaks(bridged(hr), restingHR: restingHR, hrReserve: hrReserve)
    }

    /// Share (0...1) of the time between the first and last reading that `bridged` had to estimate.
    public static func bridgedShare(_ hr: [HRSample]) -> Double {
        guard hr.count >= 2, let first = hr.first, let last = hr.last else { return 0 }
        let range = bridgeRange
        var estimated = 0
        for i in 1..<hr.count where range.contains(hr[i].ts - hr[i - 1].ts) { estimated += hr[i].ts - hr[i - 1].ts }
        return Double(estimated) / Double(max(last.ts - first.ts, 1))
    }
}
