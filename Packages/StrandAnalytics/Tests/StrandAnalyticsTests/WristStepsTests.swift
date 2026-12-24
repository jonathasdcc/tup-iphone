import XCTest
import WhoopProtocol
@testable import StrandAnalytics

/// Twin of the Android WristStepsTest: the same made-up day must give the same steps on both phones.
final class WristStepsTests: XCTestCase {
    private let start = 1_800_000_000

    /// Ninety minutes repeating still, walking, fidgeting in ten-minute blocks.
    private func day(motion: Bool = true, start: Int = 1_800_000_000) -> [GravitySample] {
        (0..<5400).map { t in
            let a = sin(Double(t) * 12.9898) * 43758.5453, u = a - a.rounded(.down)
            let b = sin(Double(t) * 78.233) * 12543.123, w = b - b.rounded(.down)
            let d: Double, angle: Double
            switch t / 600 % 3 {
            case 1: d = 0.3 + 0.15 * u; angle = 0.6 + 0.1 * u
            case 2: d = 0.02 + 0.2 * u * w; angle = 1.2 * w * (u * 2).rounded(.down)
            default: d = 0.01 + 0.005 * u; angle = 0.2
            }
            return GravitySample(ts: start + t, x: sin(angle), y: cos(angle), z: 0, dynAccel: motion ? d : nil)
        }
    }

    private func block(_ steps: [Int: Double], _ kind: Int) -> Double {
        steps.filter { ($0.key * 60 - start) / 600 % 3 == kind }.values.reduce(0, +)
    }

    func testMatchesTheTrainedModel() throws {
        let steps = WristSteps.byMinute(day())
        XCTAssertEqual(steps.values.reduce(0, +), 2594.94, accuracy: 1)
        XCTAssertEqual(try XCTUnwrap(steps[(start + 5 * 60) / 60]), 0.1782, accuracy: 1e-3)
        XCTAssertEqual(try XCTUnwrap(steps[(start + 15 * 60) / 60]), 86.4582, accuracy: 1e-3)
    }

    func testCountsWalkingAndNotStillnessOrFidgeting() {
        let steps = WristSteps.byMinute(day())
        XCTAssertTrue((75.0...125.0).contains(block(steps, 1) / 30))
        XCTAssertLessThan(block(steps, 0), 60)
        XCTAssertLessThan(block(steps, 2), 0.1 * block(steps, 1))
    }

    func testGravityAloneNeedsMostOfADay() throws {
        XCTAssertNil(WristSteps.estimate(day(motion: false)))
        let long = (0..<6).flatMap { day(motion: false, start: start + $0 * 5400) }
        XCTAssertGreaterThan(try XCTUnwrap(WristSteps.estimate(long)), 0)
    }

    func testAMotionFieldThatDoesNotFollowTheWristIsIgnored() {
        let nonsense = day().enumerated().map { i, s in
            GravitySample(ts: s.ts, x: s.x, y: s.y, z: s.z, dynAccel: i / 600 % 3 == 0 ? 0.4 : 0.01)
        }
        XCTAssertNil(WristSteps.estimate(nonsense))
    }

    func testEmptyOrSparseDataHasNoAnswer() {
        XCTAssertNil(WristSteps.estimate([]))
        XCTAssertNil(WristSteps.estimate(day().enumerated().filter { $0.offset % 60 == 0 }.map(\.element)))
    }

    func testGapsDoNotInventSteps() throws {
        let holed = day().filter { ($0.ts - start) / 600 % 3 != 1 }
        XCTAssertLessThan(try XCTUnwrap(WristSteps.estimate(holed)), 300)
    }

    func testPhoneDaysOnlyFineTune() {
        func p(_ strap: Double, _ phone: Double) -> StepsEstimateEngine.CalibrationPoint { .init(motion: strap, steps: phone) }
        XCTAssertEqual(WristSteps.scale([], manual: nil).coefficient, 1)
        XCTAssertEqual(WristSteps.scale([p(5000, 9000)], manual: nil).coefficient, 1)
        XCTAssertEqual(WristSteps.scale(Array(repeating: p(5000, 6000), count: 4), manual: nil).coefficient, 1.2, accuracy: 1e-9)
        XCTAssertEqual(WristSteps.scale(Array(repeating: p(1000, 9000), count: 4), manual: nil).coefficient, 1.6, accuracy: 1e-9)
        XCTAssertEqual(WristSteps.scale(Array(repeating: p(5000, 6000), count: 4), manual: 0.8).coefficient, 0.8)
    }
}
