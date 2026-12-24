import XCTest
@testable import StrandAnalytics

/// Twin of the Android TrendCompareTest and BodyAgeTest.
final class TrendCompareTests: XCTestCase {
    private let hrv = TrendCompare.Rule(true, 2)
    private let resting = TrendCompare.Rule(false, 1)

    func testUpIsBetterForOneFigureAndWorseForAnother() {
        XCTAssertEqual(TrendCompare.change(before: 60, now: 65, rule: hrv).verdict, .better)
        XCTAssertEqual(TrendCompare.change(before: 55, now: 58, rule: resting).verdict, .worse)
        XCTAssertEqual(TrendCompare.change(before: 58, now: 55, rule: resting).verdict, .better)
        XCTAssertEqual(TrendCompare.change(before: 60, now: 61.9, rule: hrv).verdict, .same)
    }

    func testTooFewDaysAreNotCompared() {
        XCTAssertNil(TrendCompare.compare(before: [60, 61], now: [70, 70, 70], rule: hrv))
        XCTAssertEqual(TrendCompare.compare(before: [60, 60, 60], now: [70, 70, 70], rule: hrv)!.delta, 10, accuracy: 1e-9)
    }

    func testTheUsualRangeLeavesOddDaysOut() {
        XCTAssertNil(TrendCompare.usual([Double](repeating: 60, count: 6)))
        let u = TrendCompare.usual((1...11).map(Double.init))!
        XCTAssertEqual(u.low, 3, accuracy: 1e-9)
        XCTAssertEqual(u.high, 9, accuracy: 1e-9)
        XCTAssertEqual(u.position(3), 1.0 / 3, accuracy: 1e-4)
        XCTAssertEqual(u.position(9), 2.0 / 3, accuracy: 1e-4)
        XCTAssertEqual(u.position(99), 1)
    }

    func testStandingDependsOnWhichSideIsGood() {
        let u = TrendCompare.Usual(low: 50, high: 60, min: 40, max: 70)
        XCTAssertEqual(TrendCompare.standing(60, u, higherIsBetter: true), .normal)
        XCTAssertEqual(TrendCompare.standing(61, u, higherIsBetter: true), .great)
        XCTAssertEqual(TrendCompare.standing(49, u, higherIsBetter: true), .low)
        XCTAssertEqual(TrendCompare.standing(61, u, higherIsBetter: false), .high)
        XCTAssertEqual(TrendCompare.standing(49, u, higherIsBetter: false), .great)
    }

    func testATieKeepsTheFirstRecord() {
        let days = ["2026-12-03": 90.0, "2026-12-01": 90, "2026-12-02": 50]
        XCTAssertEqual(TrendCompare.best(days, higherIsBetter: true)?.day, "2026-12-01")
        XCTAssertEqual(TrendCompare.best(days, higherIsBetter: false)?.day, "2026-12-02")
        XCTAssertNil(TrendCompare.best([:], higherIsBetter: true))
    }

    func testDayKeys() {
        XCTAssertEqual(DayKey.shift("2026-03-01", -1), "2026-02-28")
        XCTAssertEqual(DayKey.month("2026-01-15", -1), "2025-12")
        XCTAssertEqual(DayKey.bounds(month: "2024-02").last, "2024-02-29")
        XCTAssertEqual(DayKey.weekday("2024-01-01"), 1)
        XCTAssertEqual(DayKey.weekday("2026-12-24"), 4)
    }

    // MARK: - Body age

    private func inputs(rhr: Double = 55) -> VitalityEngine.Inputs {
        VitalityEngine.Inputs(chronoAge: 32, restingHR: rhr, sleepHours: 7.5, sleepConsistency: 0.85, rmssd: 60,
                              rmssdNorm: VitalityEngine.rmssdNorm(forAge: 32), steps: 9_000)
    }

    func testTheFactorsAddUpToTheDifference() {
        let r = BodyAge.compute(inputs(), strongPerWeek: 150, strengthPerWeek: 40)!
        XCTAssertEqual(r.delta, r.factors.reduce(0) { $0 + $1.years }, accuracy: 1e-9)
        XCTAssertTrue(r.factors.contains { $0.key == "zones" } && r.factors.contains { $0.key == "strength" })
    }

    func testGoodHabitsTakeYearsOffAndBadOnesAddThem() {
        func years(_ strong: Double) -> Double { BodyAge.compute(inputs(), strongPerWeek: strong, strengthPerWeek: nil)!.factors.first { $0.key == "zones" }!.years }
        XCTAssertTrue(years(200) < 0 && years(0) > 0)
        XCTAssertEqual(years(BodyAge.zonesReference), 0, accuracy: 1e-9)
        XCTAssertLessThan(BodyAge.compute(inputs(rhr: 50), strongPerWeek: nil, strengthPerWeek: nil)!.body,
                          BodyAge.compute(inputs(rhr: 75), strongPerWeek: nil, strengthPerWeek: nil)!.body)
        XCTAssertNil(BodyAge.compute(VitalityEngine.Inputs(chronoAge: 32, restingHR: 60), strongPerWeek: 150, strengthPerWeek: nil))
    }
}
