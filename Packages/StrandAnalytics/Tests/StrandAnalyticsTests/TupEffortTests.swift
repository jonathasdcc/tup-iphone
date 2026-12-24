import XCTest
import WhoopProtocol
@testable import StrandAnalytics

/// Effort counts the silences between readings and leaves passing peaks out. Twin of the Kotlin
/// `BridgedEffortTest` and `CalmEstimateTest`.
final class TupEffortTests: XCTestCase {

    private func run(_ from: Int, _ seconds: Int, _ bpm: Int, step: Int = 1) -> [HRSample] {
        stride(from: 0, to: seconds, by: step).map { HRSample(ts: from + $0, bpm: bpm) }
    }

    private func effort(_ hr: [HRSample], bridge: Bool = true) throws -> Double {
        try XCTUnwrap(StrainScorer.strain(hr, maxHR: 187, restingHR: 60, method: .banister, bridgeGaps: bridge)) * 21 / 100
    }

    func testFillsASilenceAtItsCalmerEnd() throws {
        let out = StrainScorer.bridged(run(0, 60, 80) + run(3_600, 60, 120))
        for (a, b) in zip(out, out.dropFirst()) { XCTAssertTrue(b.ts > a.ts && b.ts - a.ts <= 60) }
        let middle = try XCTUnwrap(out.min { abs($0.ts - 1_830) < abs($1.ts - 1_830) })
        XCTAssertEqual(middle.bpm, 80)
    }

    func testLeavesARealHoleAndDenseReadingsAlone() {
        let hole = run(0, 60, 80) + run(4 * 3_600, 60, 120)
        XCTAssertEqual(StrainScorer.bridged(hole), hole)
        let dense = run(0, 7_200, 95)
        XCTAssertEqual(StrainScorer.bridged(dense), dense)
        XCTAssertEqual(StrainScorer.bridgedShare(dense), 0)
    }

    func testALightAfternoonOfShortReadingsIsNotZero() throws {
        let hr = (0..<32).flatMap { run($0 * 900, 30, $0 % 4 == 0 ? 112 : 92) }
        let counted = try effort(hr)
        XCTAssertTrue((6.0...13.0).contains(counted), "\(counted)")
        XCTAssertGreaterThan(counted, try effort(hr, bridge: false))
        XCTAssertGreaterThan(StrainScorer.bridgedShare(hr), 0.9)
    }

    func testAStillDayStaysWellBelowAnActiveOne() throws {
        let still = try effort(run(0, 57_600, 72, step: 5))
        let active = try effort(run(0, 50_400, 80, step: 5) + run(50_400, 7_200, 130, step: 5))
        XCTAssertLessThan(still, 9)
        XCTAssertGreaterThan(active, still + 3)
    }

    func testAnAlarmIsNotEffort() throws {
        let up = run(0, 7_200, 58) + run(7_200, 120, 145) + run(7_320, 60, 125) + run(7_380, 60, 100)
        XCTAssertLessThan(try effort(up), 0.3)
        XCTAssertLessThan(try effort(up + run(7_440, 1_800, 78)), 0.3)
    }

    func testExerciseCountsFromItsFirstMinute() throws {
        let day = run(0, 3_600, 65) + run(3_600, 1_800, 150) + run(5_400, 3_600, 70)
        XCTAssertEqual(try effort(run(0, 1_800, 150)), try effort(day), accuracy: 0.15)
    }

    func testIntervalsKeepTheirPeaks() throws {
        let work = (0..<10).flatMap { run(1_800 + $0 * 120, 60, 165) + run(1_860 + $0 * 120, 60, 120) }
        let hr = run(0, 1_800, 70) + work + run(3_000, 1_800, 70)
        XCTAssertEqual(try effort(hr, bridge: false), try effort(hr), accuracy: 0.15)
    }

    func testALongSilenceIsCountedAtTheUsualLevelOfTheDay() throws {
        let hr = run(0, 3_600, 70) + run(3_600, 120, 140) + run(10_800, 120, 140) + run(10_920, 3_600, 70)
        XCTAssertEqual(try effort(run(0, 3_600, 70) + run(3_600, 240, 140)), try effort(hr), accuracy: 0.4)
    }

    /// The Kotlin `BanisterParityOracleTest` values, so both apps score the same day the same way.
    func testTheCurveMatchesAndroid() {
        let b = StrainScorer.banisterBMen
        let denominator = StrainScorer.logMapDenominator(method: .banister, sex: "male")
        let expected: [(share: Double, score: Double)] = [(0.10, 0), (0.15, 0), (0.20, 0), (0.35, 67.70), (0.60, 83.89), (1.00, 100)]
        for (share, score) in expected {
            let rate = share * StrainScorer.banisterScale * exp(b * share)
            let trimp = max(rate - StrainScorer.banisterBaselineRatePerMinute(b: b), 0) * 1_440
            XCTAssertEqual(StrainScorer.trimpToStrain(trimp, denominator: denominator), score, accuracy: 0.011, "\(share)")
        }
    }
}
