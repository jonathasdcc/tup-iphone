import XCTest
import WhoopStore
@testable import StrandAnalytics

/// Twin of the Kotlin `SteadyBaselineTest`, `DayBaselinesTest` and `SleepContextTest`.
final class TupBaselineTests: XCTestCase {

    private let cfg = Baselines.hrvCfg
    private func day(_ i: Int) -> String { Baselines.cutoffKey(todayKey: "2026-10-01", carryDays: -i) }
    /// A repeatable spread of nights around `mean`.
    private func nights(_ n: Int, _ mean: Double, _ swing: Double) -> [Double] {
        (0..<n).map { mean + swing * sin(Double($0) * 2.4) }
    }
    private func pairs(_ values: [Double?]) -> [DayBaselines.Night] {
        values.enumerated().map { (day: day($0.offset), value: $0.element) }
    }

    private func baselines(_ hrv: [Double?], imported: [DayBaselines.Night] = [], epoch: Double = 0,
                           since: String = "") -> DayBaselines {
        func fixed(_ v: Double, _ c: MetricCfg) -> DayBaselines.Nights {
            DayBaselines.Nights(imported: [], own: pairs(hrv.map { $0 == nil ? nil : v }), cfg: c, epoch: epoch)
        }
        return DayBaselines(
            hrv: DayBaselines.Nights(imported: imported, own: pairs(hrv), cfg: cfg, epoch: epoch),
            restingHR: fixed(55, Baselines.restingHRCfg), resp: fixed(15, Baselines.respCfg),
            skinTemp: fixed(33, Baselines.metricCfg["skin_temp"]!), newestDay: day(hrv.count - 1), since: since)
    }

    private let history: [Double?] = (0..<30).map { 50.0 + Double($0 % 5) }

    func testNightsAreCountedAndGoStaleAsBefore() {
        XCTAssertFalse(Baselines.steady(nights(3, 60, 5), cfg: cfg).usable)
        XCTAssertTrue(Baselines.steady(nights(4, 60, 5), cfg: cfg).usable)
        XCTAssertFalse(Baselines.steady(nights(13, 60, 5), cfg: cfg).trusted)
        XCTAssertTrue(Baselines.steady(nights(14, 60, 5), cfg: cfg).trusted)
        let old: [Double?] = nights(20, 60, 5) + [Double?](repeating: nil, count: 15)
        XCTAssertEqual(Baselines.steady(old, cfg: cfg).status, .stale)
        XCTAssertEqual(Baselines.steady([nil, 999], cfg: cfg).nValid, 0)
    }

    func testOneFreakNightBarelyMovesTheLevel() {
        let usual = nights(20, 60, 8)
        let moved = Baselines.steady(usual + [200], cfg: cfg).baseline - Baselines.steady(usual, cfg: cfg).baseline
        XCTAssertTrue((0.0...2.5).contains(moved), "\(moved)")
    }

    func testAnotherAppStandsInUntilTheFourthNight() {
        let lent = (0..<20).map { 80.0 + Double($0 % 3) }
        let mean = lent.reduce(0, +) / 20
        XCTAssertEqual(Baselines.steady([], cfg: cfg, lent: lent).baseline, mean, accuracy: 1e-9)
        let two = Baselines.steady([60, 60], cfg: cfg, lent: lent)
        XCTAssertEqual(two.baseline, (60 + mean) / 2, accuracy: 1e-9)
        XCTAssertTrue(two.usable)
        XCTAssertEqual(Baselines.steady([60, 60, 60, 60], cfg: cfg, lent: lent).baseline, 60, accuracy: 1e-9)
    }

    func testLaterNightsDoNotChangeAnEarlierDay() {
        let before = baselines(history).forDay(day(20))
        let after = baselines(history + [Double?](repeating: 95, count: 15)).forDay(day(20))
        XCTAssertEqual(before.hrv, after.hrv)
        XCTAssertEqual(before.restingHR, after.restingHR)
    }

    func testUsesOnlyTheSixtyNightsBeforeTheDay() throws {
        let values = [Double?](repeating: 120, count: 8) + [Double?](repeating: 50, count: 61)
        let state = try XCTUnwrap(baselines(values).forDay(day(68)).hrv)
        XCTAssertEqual(state.baseline, 50, accuracy: 1e-9)
        XCTAssertEqual(state.nValid, 60)
    }

    func testTheFirstNightsUseTheFirstFourAndThenStay() {
        let four = baselines(Array(history.prefix(4)))
        XCTAssertEqual(four.forDay(day(0)).hrv?.usable, true)
        for i in 0..<4 { XCTAssertEqual(four.forDay(day(i)).hrv, baselines(history).forDay(day(i)).hrv) }
        XCTAssertEqual(baselines(Array(history.prefix(3))).forDay(day(2)).hrv?.usable, false)
    }

    func testTheNightsLearnedAreTheOnesSinceTheApp() {
        let b = baselines(history, since: day(20))
        XCTAssertEqual(b.learned(day(19)), 0)
        XCTAssertEqual(b.learned(day(20)), 1)
        XCTAssertEqual(b.forDay(day(29)).nights, 10)
    }

    func testAnImportNeverSetsTheLevelOnceOwnNightsExist() throws {
        let own = [Double?](repeating: 60, count: 10)
        let lent: [DayBaselines.Night] = (0..<20).map { (day: Baselines.cutoffKey(todayKey: day(0), carryDays: $0 + 1), value: 120) }
        XCTAssertEqual(try XCTUnwrap(baselines(own, imported: lent).forDay(day(9)).hrv).baseline, 60, accuracy: 1e-9)
    }

    // MARK: Sleep need and regularity

    private func night(_ i: Int, hours: Double = 7.5, midMin: Int = 180) -> SleepContext.Night {
        SleepContext.Night(day: day(i), midSec: midMin * 60, hours: hours)
    }

    func testRegularity() throws {
        XCTAssertEqual(try XCTUnwrap(SleepContext.regularity((0..<10).map { night($0) })), 1, accuracy: 1e-9)
        let scattered = (0..<10).map { night($0, midMin: $0 % 2 == 0 ? 120 : 300) }
        XCTAssertEqual(try XCTUnwrap(SleepContext.regularity(scattered)), 0.625, accuracy: 1e-9)
        let midnight = (0..<10).map { night($0, midMin: $0 % 2 == 0 ? 1_430 : 10) }
        XCTAssertGreaterThan(try XCTUnwrap(SleepContext.regularity(midnight)), 0.9)
        XCTAssertNil(SleepContext.regularity((0..<4).map { night($0) }))
    }

    func testADayReadsOnlyTheNightsBeforeIt() {
        let base = (0..<20).map { night($0) }
        let later = base + (20..<30).map { night($0, hours: 9.4, midMin: 540) }
        XCTAssertEqual(SleepContext.forDay(day(20), nights: base, age: 30), SleepContext.forDay(day(20), nights: later, age: 30))
        XCTAssertGreaterThan(SleepContext.forDay(day(30), nights: later, age: 30).needHours, 8.5)
    }

    func testRestReadsTheContextStoredOnTheRow() throws {
        func row(need: Double? = nil, regularity: Double? = nil) -> DailyMetric {
            DailyMetric(day: day(0), totalSleepMin: 480, efficiency: 1, deepMin: 96, remMin: 144, lightMin: 240,
                        disturbances: nil, restingHr: nil, avgHrv: nil, recovery: nil, strain: nil, exerciseCount: nil,
                        sleepNeedMin: need, sleepRegularity: regularity)
        }
        XCTAssertEqual(try XCTUnwrap(AnalyticsEngine.Rest.composite(daily: row())), 95, accuracy: 1e-9)
        XCTAssertEqual(try XCTUnwrap(AnalyticsEngine.Rest.composite(daily: row(regularity: 1))), 100, accuracy: 1e-9)
        XCTAssertLessThan(try XCTUnwrap(AnalyticsEngine.Rest.composite(daily: row(need: 540))), 90)
    }
}
