import XCTest
@testable import StrandAnalytics
import WhoopStore

/// Twin of the Android HealthSignsTest.
final class HealthSignsTests: XCTestCase {
    private let today = "2026-12-22"
    private let wobble = [-1, 0, 1, 0, 1, -1, 0]

    private func key(_ back: Int) -> String {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "UTC")!
        let d = c.date(byAdding: .day, value: -back, to: c.date(from: DateComponents(year: 2026, month: 12, day: 22))!)!
        let p = c.dateComponents([.year, .month, .day], from: d)
        return String(format: "%04d-%02d-%02d", p.year!, p.month!, p.day!)
    }

    private func row(_ day: String, hrv: Double? = nil, rhr: Int? = nil, resp: Double? = nil, skin: Double? = nil, skinC: Double? = nil,
                     asleep: Double? = nil, strain: Double? = nil) -> DailyMetric {
        DailyMetric(day: day, totalSleepMin: asleep, efficiency: nil, deepMin: nil, remMin: nil, lightMin: nil, disturbances: nil, restingHr: rhr,
                    avgHrv: hrv, recovery: nil, strain: strain, exerciseCount: nil, skinTempDevC: skin, respRateBpm: resp, skinTempC: skinC)
    }

    private func nights(_ n: Int, skinAt: Double = 0) -> [DailyMetric] {
        (1...n).reversed().map { back in
            let w = wobble[back % 7]
            return row(key(back), hrv: 64 + 5 * Double(w), rhr: 54 + 2 * w, resp: 14.4 + 0.4 * Double(w), skin: skinAt + 0.2 * Double(w))
        }
    }

    private func last(hrv: Double = 64, rhr: Int = 54, resp: Double = 14.4, skin: Double = 0, asleep: Double? = nil) -> DailyMetric {
        row(today, hrv: hrv, rhr: rhr, resp: resp, skin: skin, asleep: asleep)
    }

    private func read(_ row: DailyMetric, _ n: Int = 30) -> [HealthSigns.Sign: HealthSigns.Reading] {
        Dictionary(uniqueKeysWithValues: HealthSigns.latest(days: nights(n) + [row], today: today, own: []).map { ($0.sign, $0) })
    }

    func testAUsualNightIsNormalOnAllFour() {
        let r = read(last())
        XCTAssertEqual(r.count, 4)
        XCTAssertTrue(r.values.allSatisfy { $0.level == .normal && (0.4...0.6).contains($0.at) })
    }

    func testVariationOnlyWorriesWhenItFallsAndRestingOnlyWhenItRises() {
        XCTAssertEqual(read(last(hrv: 120))[.hrv]?.level, .normal)
        XCTAssertEqual(read(last(hrv: 30))[.hrv]?.level, .far)
        XCTAssertEqual(read(last(rhr: 42))[.resting]?.level, .normal)
        XCTAssertEqual(read(last(rhr: 75))[.resting]?.level, .far)
        let r = read(last())
        XCTAssertNil(r[.hrv]?.high)
        XCTAssertNil(r[.resting]?.low)
    }

    func testBreathingAndSkinWorryBothWays() {
        for v in [10.0, 19.0] { XCTAssertEqual(read(last(resp: v))[.breath]?.level, .far) }
        for v in [-2.0, 2.0] { XCTAssertEqual(read(last(skin: v))[.skin]?.level, .far) }
    }

    func testTheLimitOnScreenIsWhereItChanges() throws {
        let low = try XCTUnwrap(read(last())[.hrv]?.low)
        let on = try XCTUnwrap(read(last(hrv: low))[.hrv])
        let under = try XCTUnwrap(read(last(hrv: low - 1))[.hrv])
        XCTAssertEqual(on.level, .normal)
        XCTAssertEqual(under.level, .watch)
        XCTAssertGreaterThanOrEqual(on.at, 0.25)
        XCTAssertTrue(under.at < 0.25 && under.at >= 0.125)
        let high = try XCTUnwrap(read(last())[.breath]?.high)
        XCTAssertEqual(read(last(resp: high))[.breath]?.level, .normal)
        XCTAssertEqual(read(last(resp: high + 0.1))[.breath]?.level, .watch)
    }

    func testTheDotNeverLeavesTheBar() throws {
        XCTAssertEqual(try XCTUnwrap(read(last(rhr: 110))[.resting]).at, 0.97, accuracy: 0.001)
        XCTAssertEqual(try XCTUnwrap(read(last(hrv: 6))[.hrv]).at, 0.03, accuracy: 0.001)
    }

    func testNothingIsJudgedBeforeFourteenNights() throws {
        let r = try XCTUnwrap(read(last(hrv: 20), 13)[.hrv])
        XCTAssertNil(r.level)
        XCTAssertNil(r.low)
        XCTAssertEqual(r.nights, 13)
        XCTAssertNotNil(read(last(), 14)[.hrv]?.level)
    }

    func testFirstNightsShowTheTemperatureItself() throws {
        let r = HealthSigns.latest(days: [row(today, skinC: 34.1)], today: today, own: [])
        XCTAssertEqual(r.count, 1)
        XCTAssertEqual(try XCTUnwrap(r.first).value, 34.1, accuracy: 0.001)
        XCTAssertNil(r.first?.level)
    }

    func testImportedDegreesReadAsTheDifference() throws {
        let r = try XCTUnwrap(HealthSigns.latest(days: nights(30, skinAt: 34) + [last(skin: 34.1)], today: today, own: []).first { $0.sign == .skin })
        XCTAssertEqual(try XCTUnwrap(r.usual), 0, accuracy: 0.001)
        XCTAssertTrue((-0.2...0.3).contains(r.value))
    }

    func testAnOldReadingIsNotTonights() {
        XCTAssertTrue(HealthSigns.latest(days: nights(30).filter { $0.day < key(8) }, today: today, own: []).isEmpty)
    }

    func testPastNightsAreJudgedByWhatCameBefore() {
        let p = HealthSigns.past(.resting, days: nights(40) + [last(rhr: 75)], until: today, own: [])
        XCTAssertEqual(p.count, 14)
        XCTAssertEqual(p.last?.level, .far)
        XCTAssertTrue(p.dropLast().allSatisfy { $0.level == .normal })
    }

    func testReasonsSayOnlyWhatIsKnown() {
        let q = HealthSigns.questions
        let bad = HealthSigns.reasons(day: today, days: [row(key(1), strain: 77), last(asleep: 310)], answers: [q[1]: true, q[0]: false])
        XCTAssertEqual(bad.map(\.cause), [.sleep, .effort, .alcohol])
        XCTAssertTrue(bad.allSatisfy { !$0.good })
        XCTAssertTrue(HealthSigns.reasons(day: today, days: [row(key(1), strain: 55), last(asleep: 390)], answers: [:]).isEmpty)
    }
}
