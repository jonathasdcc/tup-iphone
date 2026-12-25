import WhoopProtocol
import WhoopStore
import XCTest
@testable import StrandAnalytics

/// Twin of the Android DayMetricsTest.
final class DayMetricsTests: XCTestCase {
    private let day = 1_700_006_400
    private let zones = HRZones.zones(maxHR: 190)

    private func hr(_ from: Int, _ minutes: Int, _ bpm: Double) -> [HRBucket] {
        (0..<minutes).map { HRBucket(ts: from + $0 * 60, bpm: bpm, minBpm: bpm, maxBpm: bpm) }
    }
    /// One reading a second; `swing` is how far the wrist moves between readings.
    private func gravity(_ from: Int, _ minutes: Int, _ swing: Double) -> [GravitySample] {
        (0..<minutes * 60).map { GravitySample(ts: from + $0, x: $0 % 2 == 0 ? 0 : swing, y: 0, z: 1) }
    }
    private func sleep(_ a: Int, _ b: Int) -> CachedSleepSession {
        CachedSleepSession(startTs: a, endTs: b, efficiency: nil, restingHr: nil, avgHrv: nil, stagesJSON: nil)
    }

    func testVigorousMinutesCountTwice() {
        let s = DayMetrics.strong(hr(day, 10, 80) + hr(day, 45, 125) + hr(day, 25, 165), zones: zones)
        XCTAssertEqual(s, DayMetrics.Strong(45, 25))
        XCTAssertEqual(s.points, 95)
    }

    func testEachMinuteLandsInItsZoneAndRestInNone() {
        let z = DayMetrics.zoneMinutes(hr(day, 10, 80) + hr(day, 5, 100) + hr(day, 45, 125) + hr(day, 7, 140) + hr(day, 25, 165) + hr(day, 2, 185), zones: zones)
        XCTAssertEqual(z, [5, 45, 7, 25, 2])
        XCTAssertEqual(DayMetrics.strong(byZone: z), DayMetrics.Strong(52, 27))
    }

    func testLoadWaitsForTwoWeeksAndReadsTheLastOneAgainstTheMonth() {
        func run(_ n: Int, _ v: Double?) -> [Double?] { Array(repeating: v, count: n) }
        XCTAssertNil(DayMetrics.load([]))
        XCTAssertNil(DayMetrics.load(run(15, nil) + run(13, 50)))
        XCTAssertNil(DayMetrics.load(run(21, 50) + run(3, 50) + run(4, nil)))
        let same = DayMetrics.load(run(28, 50))
        XCTAssertEqual(same?.pct, 100)
        XCTAssertEqual(same?.level, 0)
        XCTAssertEqual(DayMetrics.load(run(21, 30) + run(7, 80))?.level, 1)
        XCTAssertEqual(DayMetrics.load(run(21, 60) + run(7, 20))?.level, -1)
    }

    func testTheDaySplitsIntoStillLightAndActive() {
        let at = day + 9 * 3_600
        let s = DayMetrics.still(gravity: gravity(at, 60, 0) + gravity(at + 3_600, 30, 0.6), heart: [], asleep: [], dayStart: day, end: day + 86_400)!
        XCTAssertEqual(Double(s.still), 60, accuracy: 1)
        XCTAssertEqual(Double(s.active), 30, accuracy: 1)
        XCTAssertEqual(s.firstHour, 9)
        XCTAssertEqual(s.periods.count, 1)
        XCTAssertEqual(Double(s.longest!.minutes), 60, accuracy: 1)
        XCTAssertEqual(s.knownHours, 2)
        XCTAssertEqual(s.movingHours, 1)
    }

    func testSleepAndAStrapOffTheWristAreNotSittingStill() {
        let at = day + 6 * 3_600
        let g = gravity(at, 180, 0)
        let s = DayMetrics.still(gravity: g, heart: hr(at + 3_600, 60, 60), asleep: [at...at + 1_800], dayStart: day, end: day + 86_400)!
        XCTAssertTrue((60...71).contains(s.still), "\(s.still)")
        XCTAssertNil(DayMetrics.still(gravity: g, heart: [], asleep: [at...at + 20_000], dayStart: day, end: day + 86_400))
        XCTAssertNil(DayMetrics.still(gravity: [], heart: [], asleep: [], dayStart: day, end: day + 86_400))
    }

    func testTheNightIsReadAgainstTheQuietDayBeforeIt() {
        let start = day + 23 * 3_600, end = start + 8 * 3_600, low = start + 4 * 3_600
        let heart = hr(day + 9 * 3_600, 600, 72) + hr(day + 19 * 3_600, 60, 160) + hr(start, 240, 58) + hr(low, 10, 50) + hr(low + 600, 230, 58)
        let n = DayMetrics.night(heart, start: start, end: end, asleep: [start...end], zones: zones)!
        XCTAssertEqual(n.awakeBpm, 72, accuracy: 0.01)
        XCTAssertEqual(n.lowBpm, 50, accuracy: 0.01)
        XCTAssertEqual(n.lowSec, low + 300)
        XCTAssertEqual(n.dropPct, (72 - n.asleepBpm) / 72 * 100, accuracy: 0.01)
        XCTAssertNil(DayMetrics.night(hr(start, 480, 58), start: start, end: end, asleep: [start...end], zones: zones))
    }

    private func ordinary(_ effort: [HRBucket] = [], nowHour: Int = 23) -> DayEnergy.Day {
        let night = DayEnergy.Sleep(start: day - 3_600, end: day + 7 * 3_600, recovery: 66, rest: 80)
        let busy = Set(effort.map(\.ts))
        let heart = hr(day - 86_400, 1_380, 62) + hr(day - 3_600, 480, 55) + hr(day + 7 * 3_600, (nowHour - 7) * 60, 70).filter { !busy.contains($0.ts) } + effort
        return DayEnergy.run(from: day - 86_400, to: day + nowHour * 3_600, dayStarts: [day - 86_400, day], nights: [night], naps: [], heart: heart, resting: 55, maxHr: 190)[1]!
    }

    func testANightFillsTheEnergyAndTheDaySpendsIt() {
        let d = ordinary()
        XCTAssertEqual(d.wake!, 66 * 0.6 + 80 * 0.4, accuracy: 1)
        XCTAssertTrue((40...52).contains(d.now), "\(d.now)")
        XCTAssertTrue(d.flow.sleep > 0 && d.flow.effort == 0)
        XCTAssertNil(d.late)
        let hard = ordinary(hr(day + 18 * 3_600, 45, 150))
        XCTAssertTrue((12...26).contains(d.now - hard.now), "\(d.now - hard.now)")
        XCTAssertTrue((20...40).contains(hard.now))
    }

    func testTheForecastGoesOnSpendingUntil23h() {
        let d = ordinary(nowHour: 15)
        XCTAssertEqual(d.late!, d.now - 8 * 1.6, accuracy: 0.05)
    }

    func testWhatFilledAndSpentAddsUp() {
        for h in 9...23 {
            for e in [0, 20, 45, 90] {
                let d = ordinary(h > 12 ? hr(day + 11 * 3_600, e, 155) : [], nowHour: h)
                let f = d.flow
                XCTAssertEqual(f.start + f.sleep - f.routine - f.effort - f.tension + f.pause, f.end, accuracy: 0.01)
                let w = DayEnergy.whole(f)
                XCTAssertEqual(w.count, 7)
                XCTAssertEqual(w.dropLast().reduce(0, +), w[6])
                XCTAssertTrue(d.low >= 0 && d.high <= 100)
            }
        }
    }

    func testTensionIsAQuietBodyWithAFastHeart() {
        let heart = hr(day - 86_400, 1_440, 60) + hr(day, 600, 60) + hr(day + 36_000, 60, 85)
        let d = DayEnergy.run(from: day - 86_400, to: day + 39_600, dayStarts: [day - 86_400, day],
                              nights: [DayEnergy.Sleep(start: day - 3_600, end: day + 7 * 3_600, recovery: 70, rest: 70)], naps: [], heart: heart, resting: 55, maxHr: 190)[1]!
        XCTAssertEqual(d.flow.tension, 3, accuracy: 0.2)
    }

    func testTheLongestSleepIsTheNightAndTheRestAreNaps() {
        let night = sleep(day - 3_600, day + 25_000), nap = sleep(day + 50_000, day + 53_000)
        let r = DayMetrics.mainAndNaps([nap, night], dayStart: day, dayEnd: day + 86_400)
        XCTAssertEqual(r.main, night)
        XCTAssertEqual(r.naps, [nap])
        XCTAssertNil(DayMetrics.mainAndNaps([nap], dayStart: day, dayEnd: day + 86_400).main)
    }

    func testOnlyStrengthWorkCountsAsStrength() {
        let rows = ["Weightlifting", "Running"].map {
            WorkoutRow(startTs: day, endTs: day + 3_600, sport: $0, source: "t", durationS: nil, energyKcal: nil, avgHr: nil, maxHr: nil, strain: nil,
                       distanceM: nil, zonesJSON: nil, notes: nil, steps: nil)
        }
        XCTAssertEqual(DayMetrics.strengthPerWeek(rows, from: day, days: 28), 15, accuracy: 0.01)
    }
}
