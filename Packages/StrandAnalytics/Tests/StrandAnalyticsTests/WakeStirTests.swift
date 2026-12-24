import XCTest
@testable import StrandAnalytics

final class WakeStirTests: XCTestCase {
    private let now = 1_800_000_000

    /// One reading a minute, the last `risen` of them at `high`.
    private func night(_ minutes: Int, risen: Int = 0, high: Int = 62, endedAgo: Int = 0) -> [(ts: Int, bpm: Int)] {
        (0..<minutes).map { m in (ts: now - (endedAgo + minutes - 1 - m) * 60, bpm: m >= minutes - risen ? high : 50) }
    }

    func testASettledHeartIsLeftAsleep() { XCTAssertFalse(WakeStir.stirring(night(180), now: now)) }
    func testAHeartThatHasRisenIsStirring() { XCTAssertTrue(WakeStir.stirring(night(180, risen: 5), now: now)) }
    func testASmallRiseIsNotEnough() { XCTAssertFalse(WakeStir.stirring(night(180, risen: 5, high: 53), now: now)) }
    func testTooFewOrOldReadingsNeverWakeAnyone() {
        XCTAssertFalse(WakeStir.stirring([], now: now))
        XCTAssertFalse(WakeStir.stirring(night(40, risen: 5), now: now))
        XCTAssertFalse(WakeStir.stirring(night(180, risen: 5, endedAgo: 20), now: now))
    }
}
