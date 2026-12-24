import Foundation
import WhoopProtocol

/// What a night looks like on a strap whose history brings motion but no heart rate (WHOOP 4.0 layout v25).
///
/// With the app closed such a strap gives a heart rate only when the phone visits it, so an hour without one
/// says "no visit", not "off the wrist". These rules tell the two apart, and use what little heart rate there
/// is to take the sofa and the lie-in off the ends of the night. On a strap that banks both together they
/// change nothing but the ends, and only where motion AND heart rate say awake. Twin of Android's `NightWear`.
enum NightWear {
    private static let minute = 60
    /// Fewer minutes than this outside the run cannot say how the strap behaves.
    private static let minOutsideMinutes = 30
    private static let bankedTogether = 0.5

    /// Does this strap bank heart rate along with motion? Asked of the minutes OUTSIDE `p`, where the answer
    /// does not depend on the night in question. True when it cannot tell, which keeps the older rule.
    static func hrComesWithMotion(_ p: SleepStager.Period, _ grav: [GravitySample], _ hr: [HRSample]) -> Bool {
        let withHr = Set(hr.map { $0.ts / minute })
        var minutes = 0, both = 0, last = Int.min
        for g in grav where g.ts < p.start || g.ts > p.end {
            let m = g.ts / minute
            if m == last { continue }
            last = m
            minutes += 1
            if withHr.contains(m) { both += 1 }
        }
        return minutes < minOutsideMinutes || Double(both) >= Double(minutes) * bankedTogether
    }

    private static let hole = 3 * 3_600

    /// Cuts a run where the strap recorded nothing at all for three hours or more. Stillness on both sides of a
    /// day with a flat battery used to join into one stretch too long to be a night, and the real night in it
    /// went with it. Pieces are kept only where someone turned over in them.
    static func splitAtHoles(_ runs: [SleepStager.Period], _ grav: [GravitySample]) -> [SleepStager.Period] {
        var holes: [(last: Int, next: Int)] = []
        for (a, b) in zip(grav, grav.dropFirst()) where b.ts - a.ts >= hole { holes.append((a.ts, b.ts)) }
        if holes.isEmpty { return runs }
        return runs.flatMap { run -> [SleepStager.Period] in
            var out: [SleepStager.Period] = []
            var from = run.start
            for h in holes where h.last >= from && h.next <= run.end {
                if h.last > from { out.append(.init(stage: run.stage, start: from, end: h.last)) }
                from = h.next
            }
            if out.isEmpty && from == run.start { return [run] }
            if run.end > from { out.append(.init(stage: run.stage, start: from, end: run.end)) }
            // A piece that never turns over could as well be a strap on a table: then nothing changes.
            let slept = out.filter { turnsLikeASleeper($0, grav) }
            return slept.isEmpty ? [run] : slept
        }
    }

    private static let joinMax = 90 * minute
    private static let joinAwakeMax = 15 * minute

    /// Gives a night back the short pieces before it that only a silence in the recording cut off. They used to
    /// be thrown away for being short, and the night began when the recording came back. `asleep` is asked of the
    /// earlier piece; a strap taken off in between, or a real stretch of moving about, keeps them apart. Only the
    /// start moves, and only for pieces that begin at night: by day a silence says nothing.
    static func joinAcrossSilence(_ runs: [SleepStager.Period], _ grav: [GravitySample], _ wristOff: [(start: Int, end: Int)],
                                  tzOffsetSeconds: Int, asleep: (SleepStager.Period) -> Bool) -> [SleepStager.Period] {
        let silent = SleepStager.maxGapMin * minute
        let silences = zip(grav, grav.dropFirst()).filter { $1.ts - $0.ts > silent }.map { (from: $0.ts, to: $1.ts) }
        if silences.isEmpty { return runs }
        let whole = SleepStager.minSleepMin * minute
        func belongs(_ piece: SleepStager.Period, _ night: SleepStager.Period) -> Bool {
            let gap = night.start - piece.end
            if gap < 0 || gap > joinMax || night.end - night.start <= whole || piece.end - piece.start > whole { return false }
            let quiet = silences.reduce(0) { $0 + max(0, min($1.to, night.start) - max($1.from, piece.end)) }
            return quiet > silent && gap - quiet <= joinAwakeMax
                && !wristOff.contains { $0.start < night.start && $0.end > piece.end }
                && SleepStager.isOvernightOnset(piece.start, tzOffsetSeconds: tzOffsetSeconds) && asleep(piece)
        }
        var out: [SleepStager.Period] = []
        for run in runs.reversed() {
            // Between two pieces of sleep there may be a run of moving; a joined night swallows it.
            if run.stage == "sleep", let at = out.firstIndex(where: { $0.stage == "sleep" }), belongs(run, out[at]) {
                let night = out[at]
                out.replaceSubrange(0...at, with: [.init(stage: night.stage, start: run.start, end: night.end)])
            } else {
                out.insert(run, at: 0)
            }
        }
        return out
    }

    private static let postureBin = 5 * minute
    private static let postureTurnDeg = 12.0
    private static let hoursPerTurn = 3.0
    private static let hrHoursFraction = 0.5

    /// Was the strap on a wrist through `p`? A sleeper turns over many times a night and a strap on a table
    /// never does. A pulse seen in half of the hours is proof enough on its own.
    static func worn(_ p: SleepStager.Period, _ grav: [GravitySample], _ hr: [HRSample]) -> Bool {
        let hours = Double(p.end - p.start) / 3_600
        let hrHours = Set(hr.lazy.filter { $0.ts >= p.start && $0.ts <= p.end }.map { ($0.ts - p.start) / 3_600 }).count
        return Double(hrHours) >= hours * hrHoursFraction || turnsLikeASleeper(p, grav)
    }

    private static func turnsLikeASleeper(_ p: SleepStager.Period, _ grav: [GravitySample]) -> Bool {
        postureTurns(p, grav) >= max(1, Int(Double(p.end - p.start) / 3_600 / hoursPerTurn))
    }

    static func postureTurns(_ p: SleepStager.Period, _ grav: [GravitySample]) -> Int {
        var sums: [Int: SIMD3<Double>] = [:]
        for g in grav where g.ts >= p.start && g.ts <= p.end {
            sums[(g.ts - p.start) / postureBin, default: .zero] += SIMD3(g.x, g.y, g.z)
        }
        var turns = 0
        var held: SIMD3<Double>?
        for (_, v) in sums.sorted(by: { $0.key < $1.key }) {
            guard let h = held else {
                held = v
                continue
            }
            let norm = (h * h).sum().squareRoot() * (v * v).sum().squareRoot()
            if norm <= 0 { continue }
            let cosine = min(1, max(-1, (h * v).sum() / norm))
            if acos(cosine) * 180 / .pi >= postureTurnDeg {
                turns += 1
                held = v
            }
        }
        return turns
    }

    private static let edgeBin = 5 * minute
    private static let edgeHrReach = 15 * minute
    private static let edgeMax = 4 * 3_600
    private static let edgeMin = 15 * minute
    private static let awakeHr = 1.10
    private static let awakeMotion = 2.5
    private static let awakeMotionFloor = 0.03

    /// `p` without the still-but-awake stretches at its ends. A stretch goes only while BOTH hold: it moves
    /// clearly more than the middle of the night, and the pulse nearest to it is clearly above the night's.
    /// No pulse near by means no change: the edge is then a guess, and a guess must not move the clock.
    static func trimmed(_ p: SleepStager.Period, _ grav: [GravitySample], _ deltas: [Double], _ hr: [HRSample]) -> SleepStager.Period {
        let n = (p.end - p.start) / edgeBin
        if n < SleepStager.minSleepMin / 5 + 3 { return p }
        var total = [Int](repeating: 0, count: n), moving = total
        for (i, g) in grav.enumerated() where g.ts >= p.start && g.ts < p.start + n * edgeBin {
            let b = (g.ts - p.start) / edgeBin
            total[b] += 1
            if deltas[i] >= SleepStager.gravityStillThresholdG { moving[b] += 1 }
        }
        func share(_ b: Int) -> Double { total[b] == 0 ? 0 : Double(moving[b]) / Double(total[b]) }
        let near = hr.filter { $0.ts >= p.start - edgeHrReach && $0.ts <= p.end + edgeHrReach }
        let core = (n / 4)..<(n - n / 4)
        let coreFrom = p.start + core.lowerBound * edgeBin, coreTo = p.start + core.upperBound * edgeBin
        let coreHr = near.filter { $0.ts >= coreFrom && $0.ts < coreTo }.map { Double($0.bpm) }
        if coreHr.count < SleepStager.hrRefineMinSamples { return p }
        let nightHr = HRVAnalyzer.median(coreHr)
        let motionBar = max(HRVAnalyzer.median(core.map(share)) * awakeMotion, awakeMotionFloor)
        func awake(_ b: Int) -> Bool {
            if share(b) < motionBar { return false }
            let from = p.start + b * edgeBin
            var seen = near.filter { $0.ts >= from && $0.ts < from + edgeBin }
            if seen.isEmpty {
                let mid = from + edgeBin / 2
                guard let best = near.min(by: { abs($0.ts - mid) < abs($1.ts - mid) }), abs(best.ts - mid) <= edgeHrReach else { return false }
                seen = near.filter { abs($0.ts - best.ts) <= minute }
            }
            return HRVAnalyzer.median(seen.map { Double($0.bpm) }) >= nightHr * awakeHr
        }
        let most = min(edgeMax / edgeBin, n - SleepStager.minSleepMin / 5 - 1)
        var lead = 0, tail = 0
        while lead < most && awake(lead) { lead += 1 }
        while lead + tail < most && awake(n - 1 - tail) { tail += 1 }
        var out = p
        if lead * edgeBin >= edgeMin { out.start = p.start + lead * edgeBin }
        if tail * edgeBin >= edgeMin { out.end = p.start + (n - tail) * edgeBin }
        return out
    }
}
