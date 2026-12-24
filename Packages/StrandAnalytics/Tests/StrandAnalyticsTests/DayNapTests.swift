import WhoopProtocol
import XCTest
@testable import StrandAnalytics

/// Twin of Android's DayNapTest.
final class DayNapTests: XCTestCase {
    private let noon = 1_780_315_200          // 12:00 UTC
    private var napStart: Int { noon + 3_600 }
    private var napEnd: Int { napStart + 34 * 60 }

    /// Reading every ten seconds from 12:00 to 15:00: awake and moving, but for `quiet`.
    private func motion(_ quiet: [Range<Int>]? = nil, until: Int? = nil) -> [GravitySample] {
        let still = quiet ?? [napStart..<napEnd]
        return stride(from: noon, to: until ?? noon + 3 * 3_600, by: 10).map { t in
            let s = still.contains { $0.contains(t) } ? 0.0 : 0.4
            return GravitySample(ts: t, x: (t / 10) % 2 == 0 ? s / 2 : -s / 2, y: 0, z: 1)
        }
    }

    private func heart(asleep: Int = 56, awake: Int = 78, until: Int? = nil) -> [HRSample] {
        stride(from: noon, to: until ?? noon + 3 * 3_600, by: 5).map { HRSample(ts: $0, bpm: (napStart..<napEnd).contains($0) ? asleep : awake) }
    }

    func testAClearNapIsFoundWithItsTimes() throws {
        let f = try XCTUnwrap(DayNap.find(gravity: motion(), hr: heart(), restingHr: 54))
        XCTAssertTrue(f.sure)
        XCTAssertEqual(Double(f.nap.start), Double(napStart), accuracy: 180)
        XCTAssertEqual(Double(f.nap.end), Double(napEnd), accuracy: 180)
    }

    func testLyingAwakeIsNotANap() { XCTAssertNil(DayNap.find(gravity: motion(), hr: heart(asleep: 74), restingHr: 54)) }

    func testWhatIsNotClearIsAsked() throws {
        XCTAssertFalse(try XCTUnwrap(DayNap.find(gravity: motion(), hr: heart(asleep: 64), restingHr: 54)).sure)
        XCTAssertFalse(try XCTUnwrap(DayNap.find(gravity: motion(), hr: heart(), restingHr: nil)).sure)
    }

    func testAStrapOffTheWristIsNotANap() {
        XCTAssertNil(DayNap.find(gravity: motion(), hr: [], restingHr: 54))
        XCTAssertNil(DayNap.find(gravity: motion(), hr: heart().filter { !(napStart..<napEnd).contains($0.ts) }, restingHr: 54))
    }

    func testOneStillGoingOnWaitsForItsEnd() {
        XCTAssertNil(DayNap.find(gravity: motion(until: napEnd - 300), hr: heart(until: napEnd - 300), restingHr: 54))
    }

    func testTurningOverDoesNotEndIt() throws {
        let turn = napStart + 15 * 60
        let f = try XCTUnwrap(DayNap.find(gravity: motion([napStart..<turn, (turn + 60)..<napEnd]), hr: heart(), restingHr: 54))
        XCTAssertEqual(Double(f.nap.end - f.nap.start) / 60, 34, accuracy: 4)
    }

    func testTenMinutesOnTheSofaIsNotANap() {
        XCTAssertNil(DayNap.find(gravity: motion([napStart..<(napStart + 600)]), hr: heart(), restingHr: 54))
    }

    func testWhatIsAlreadyToldIsNotFoundAgain() {
        XCTAssertNil(DayNap.find(gravity: motion(), hr: heart(), restingHr: 54, taken: [(napStart + 300, napEnd)]))
    }

    func testTheSearchStartsAfterTheNight() {
        let midnight = noon - 12 * 3_600
        XCTAssertEqual(DayNap.searchFrom(now: noon, offsetSec: 0, wokeAt: midnight + 6 * 3_600), midnight + 9 * 3_600)
        XCTAssertEqual(DayNap.searchFrom(now: noon, offsetSec: 0, wokeAt: midnight + 10 * 3_600), midnight + 11 * 3_600)
        XCTAssertFalse(DayNap.inDaytime(midnight + 8 * 3_600, offsetSec: 0))
        XCTAssertTrue(DayNap.inDaytime(noon, offsetSec: -3 * 3_600))
        XCTAssertFalse(DayNap.inDaytime(noon + 12 * 3_600, offsetSec: 0))
    }
}
