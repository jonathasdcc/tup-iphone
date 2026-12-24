import XCTest
@testable import StrandAnalytics
import WhoopProtocol
import WhoopStore

/// Twin of the Android ScoreReasonsTest.
final class ScoreReasonsTests: XCTestCase {
    private func base(_ mean: Double, _ spread: Double, _ n: Int = 20) -> BaselineState {
        BaselineState(baseline: mean, spread: spread, nValid: n, nightsSinceUpdate: 0, status: n < 4 ? .calibrating : .trusted)
    }
    private var hrvBase: BaselineState { base(64, 5.4) }
    private var rhrBase: BaselineState { base(54, 2) }
    private var respBase: BaselineState { base(14.4, 0.5) }

    private func why(_ hrv: Double, _ rhr: Double, _ resp: Double?, _ sleep: Double?, _ skin: Double?, shift: Double = 0) -> ScoreReasons.Recovery? {
        guard let score = RecoveryScorer.recovery(hrv: hrv, rhr: rhr, resp: resp, hrvBaseline: hrvBase, rhrBaseline: rhrBase, respBaseline: respBase,
                                                  sleepPerf: sleep, skinTempDev: skin) else { return nil }
        return ScoreReasons.recovery(shown: score + shift, hrv: hrv, resting: rhr, breath: resp, sleep: sleep, skin: skin,
                                     hrvBase: hrvBase, restingBase: rhrBase, breathBase: respBase)
    }

    func testWholeSharesAddUpWithAnySigns() {
        for _ in 0..<500 {
            let parts = (0..<Int.random(in: 1..<8)).map { _ in Double.random(in: -30..<40) }
            let total = Int(parts.reduce(0, +).rounded()) + Int.random(in: -1...1)
            XCTAssertEqual(ScoreReasons.wholeShares(parts, total: total).reduce(0, +), total)
        }
        XCTAssertEqual(ScoreReasons.wholeShares([], total: 3), [])
    }

    func testRecoveryPointsAlwaysReachTheScore() throws {
        for _ in 0..<1_000 {
            let w = try XCTUnwrap(why(.random(in: 25..<120), .random(in: 42..<75), Bool.random() ? .random(in: 12..<18) : nil,
                                      Int.random(in: 0..<5) > 0 ? .random(in: 0.3..<1) : nil, Bool.random() ? .random(in: -2..<2) : nil))
            XCTAssertEqual(w.start, 58)
            XCTAssertEqual(w.start + w.parts.reduce(0) { $0 + ($1.points ?? 0) }, w.total)
            XCTAssertEqual(w.parts.reduce(0) { $0 + ($1.weight ?? 0) }, 1, accuracy: 1e-9)
        }
    }

    func testRecoverySignsFollowTheBody() throws {
        let w = try XCTUnwrap(why(71, 52, 14.9, 0.84, 0.4))
        func points(_ i: ScoreReasons.RecoveryInput) -> Int { w.parts.first { $0.input == i }?.points ?? 0 }
        XCTAssertGreaterThan(points(.hrv), 0)
        XCTAssertGreaterThan(points(.resting), 0)
        XCTAssertLessThan(points(.breath), 0)
        XCTAssertLessThan(points(.skin), 0)
    }

    func testOpposingInputsThatCancelStaySmall() throws {
        // HRV and resting heart pull apart so the sum is almost zero: no part may blow up.
        let w = try XCTUnwrap(why(64 - 5.4 * 0.2, 54 - 2 * 0.55, nil, 0.85, nil))
        XCTAssertEqual(w.start + w.parts.reduce(0) { $0 + ($1.points ?? 0) }, w.total)
        XCTAssertTrue(w.parts.allSatisfy { abs($0.points ?? 0) <= 8 })
        XCTAssertTrue(try XCTUnwrap(why(64, 54, 14.4, 0.85, 0)).parts.allSatisfy { $0.points == 0 })
    }

    func testUnmeasuredInputsStayOut() throws {
        let w = try XCTUnwrap(why(71, 52, nil, 0.84, nil))
        XCTAssertNil(w.parts.first { $0.input == .breath }?.points)
        XCTAssertNil(w.parts.first { $0.input == .skin }?.weight)
    }

    func testAScoreMadeElsewhereIsNotExplained() {
        XCTAssertNil(why(71, 52, 14.9, 0.84, 0.4, shift: 6))
        XCTAssertNil(ScoreReasons.recovery(shown: 70, hrv: 71, resting: 52, breath: nil, sleep: 0.84, skin: nil,
                                           hrvBase: base(64, 5.4, 2), restingBase: rhrBase, breathBase: nil))
    }

    private func night(_ asleep: Double, _ need: Double?, _ eff: Double, _ deep: Double?, _ rem: Double?, _ reg: Double?) -> DailyMetric {
        DailyMetric(day: "2026-12-22", totalSleepMin: asleep, efficiency: eff, deepMin: deep, remMin: rem, lightMin: nil, disturbances: nil,
                    restingHr: nil, avgHrv: nil, recovery: nil, strain: nil, exerciseCount: nil, sleepNeedMin: need, sleepRegularity: reg)
    }

    func testSleepPartsAreTheScorersOwn() throws {
        for _ in 0..<1_000 {
            let asleep = Double.random(in: 60..<620)
            let d = night(asleep, Bool.random() ? .random(in: 480..<570) : nil, .random(in: 0.4..<1),
                          Int.random(in: 0..<6) > 0 ? asleep * .random(in: 0..<0.3) : nil, asleep * .random(in: 0..<0.35), Bool.random() ? .random(in: 0..<1) : nil)
            let score = try XCTUnwrap(AnalyticsEngine.Rest.composite(daily: d))
            let s = try XCTUnwrap(ScoreReasons.sleep(shown: score, day: d))
            XCTAssertEqual(s.parts.reduce(0) { $0 + $1.points }, Int(score.rounded()))
            XCTAssertTrue(s.parts.allSatisfy { (0...$0.max).contains($0.points) })
        }
        let usual = night(432, 495, 0.93, 66, 90, 0.72)
        XCTAssertEqual(ScoreReasons.sleep(shown: 84, day: usual)?.parts.map(\.points), [44, 19, 14, 7])
        XCTAssertNil(ScoreReasons.sleep(shown: 91, day: usual))
        let percent = night(432, 495, 93, 66, 90, 0.72)
        XCTAssertNil(ScoreReasons.sleep(shown: try XCTUnwrap(AnalyticsEngine.Rest.composite(daily: percent)), day: percent))
    }

    private let zones = HRZones.zones(maxHR: 187, source: "tanaka")
    private let spans = [ScoreReasons.Span(start: 1_000 * 60, end: 1_032 * 60), ScoreReasons.Span(start: 740 * 60, end: 758 * 60)]

    /// Midnight at 0: a quiet day at 95, a walk at 12:20, a run at 16:40, and nobody measured 13:00 to 14:30.
    private func day(gap: Bool = true) -> [HRSample] {
        (0..<1_140).filter { !(gap && (780...869).contains($0)) }.map { m in
            let bpm: Int
            switch m {
            case 0...419: bpm = 54
            case 740...757: bpm = 106
            case 1_000...1_031: bpm = 146
            default: bpm = 95
            }
            return HRSample(ts: m * 60, bpm: bpm)
        }
    }

    private func load(_ hr: [HRSample], _ method: StrainScorer.Method, shift: Double = 0) throws -> ScoreReasons.Load? {
        let shown = try XCTUnwrap(StrainScorer.strain(hr, maxHR: 187, restingHR: 52, method: method, sex: "male", bridgeGaps: true))
        return ScoreReasons.effort(shown: shown + shift, hr: hr, dayStart: 0, maxHR: 187, restingHR: 52, method: method, sex: "male", spans: spans, zones: zones)
    }

    func testEffortSplitsAddUpEveryWay() throws {
        for method in [StrainScorer.Method.edwards, .banister] {
            let l = try XCTUnwrap(load(day(), method))
            XCTAssertEqual(l.spans.reduce(0, +) + l.rest, l.total, accuracy: 1e-6)
            XCTAssertEqual(l.zones.reduce(0, +), l.total, accuracy: 1e-6)
            XCTAssertEqual(l.hours.reduce(0) { $0 + $1.real + $1.guessed }, l.total, accuracy: 1e-6)
            XCTAssertEqual(l.hours.reduce(0) { $0 + $1.guessed }, l.estimated, accuracy: 1e-6)
            let shown = l.score * 0.21
            XCTAssertEqual(Int((ScoreReasons.points(l.spans + [l.rest], load: l.total, shown: shown, unit: 0.1).reduce(0, +) * 10).rounded()), Int((shown * 10).rounded()))
        }
    }

    func testEffortLoadIsTheScorersOwn() throws {
        let l = try XCTUnwrap(load(day(), .banister))
        XCTAssertEqual(StrainScorer.trimpToStrain(l.total, denominator: StrainScorer.logMapDenominator(method: .banister, sex: "male")), l.score, accuracy: 0.011)
    }

    func testEffortEstimateOnlyWhereNothingWasMeasured() throws {
        let l = try XCTUnwrap(load(day(), .banister))
        XCTAssertTrue(l.hours[13].guessed > 0 && l.hours[14].guessed > 0)
        XCTAssertEqual(l.hours[16].guessed, 0)
        XCTAssertEqual(try XCTUnwrap(load(day(gap: false), .banister)).estimated, 0)
        XCTAssertEqual(l.hourSpan[16], 0)
        XCTAssertNil(l.hourSpan[10])
    }

    func testEffortFromElsewhereIsNotExplained() throws {
        XCTAssertNotNil(try load(day(), .banister, shift: 2))
        XCTAssertNil(try load(day(), .banister, shift: 12))
        XCTAssertNil(ScoreReasons.effort(shown: 30, hr: [], dayStart: 0, maxHR: 187, restingHR: 52, method: .banister, sex: "male", spans: spans, zones: zones))
    }
}
