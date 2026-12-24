import WhoopProtocol
import XCTest
@testable import StrandAnalytics

/// Resting 55, maximum 193: the detector's gate is 85 and an effort begins near 110.
final class WorkoutAskTests: XCTestCase {
    private let t0 = 1_000_000
    private func hr(_ from: Int, _ to: Int, _ bpm: Int) -> [HRSample] { (from * 60..<to * 60).map { HRSample(ts: t0 + $0, bpm: bpm) } }
    private func moves(_ from: Int, _ to: Int, by: Double = 0.4) -> [GravitySample] {
        (from * 60..<to * 60).map { GravitySample(ts: t0 + $0, x: $0 % 2 == 0 ? by : 0, y: 0, z: 1) }
    }
    private func asks(_ hr: [HRSample], _ gravity: [GravitySample], now: Int? = nil, line: UInt = #line) -> Bool {
        let found = AutoWorkoutDetector.detect(hr: hr.map { (ts: $0.ts, bpm: $0.bpm) }, restingBpm: 55, motion: nil, savedSpans: [])
        XCTAssertEqual(found.count, 1, "the detector itself finds it", line: line)
        return found.first.map { WorkoutAsk.worthAsking($0, hr: hr, gravity: gravity, restingHr: 55, maxHr: 193, now: now ?? t0 + 86_400) } ?? false
    }

    func testAnEffortIsAsked() {
        XCTAssertTrue(asks(hr(0, 30, 145), moves(0, 30)))
        XCTAssertTrue(asks(hr(0, 30, 114), moves(0, 30, by: 0.15)), "a brisk walk")
    }
    func testDoingThingsAroundTheHouseIsNot() { XCTAssertFalse(asks(hr(0, 40, 95), moves(0, 40))) }
    func testARacingHeartWithoutMovementIsNot() {
        XCTAssertFalse(asks(hr(0, 30, 120), moves(0, 30, by: 0)))
        XCTAssertFalse(asks(hr(0, 30, 145), []))
    }
    func testShortReadingsFarApartAreNot() { XCTAssertFalse(asks(hr(0, 1, 120) + hr(10, 11, 120) + hr(20, 21, 120), moves(0, 21))) }
    func testOneStillGoingOnWaits() {
        XCTAssertFalse(asks(hr(0, 30, 145), moves(0, 30), now: t0 + 31 * 60))
        XCTAssertTrue(asks(hr(0, 30, 145), moves(0, 30), now: t0 + 41 * 60))
    }
}
