import XCTest
import WhoopProtocol
@testable import StrandAnalytics

/// Nights on a strap that banks motion only: the pulse is there just when the phone visits it.
final class NightWearTests: XCTestCase {
    private let midnight = 1_749_513_600
    private let bed = -0.67, wake = 7.0
    private func at(_ hour: Double) -> Int { midnight + Int(hour * 3_600) }
    private var from: Int { at(-12) }
    private var to: Int { at(12) }

    private struct Dice: RandomNumberGenerator {
        var state: UInt64
        mutating func next() -> UInt64 {
            state &+= 0x9E37_79B9_7F4A_7C15
            var z = state
            z = (z ^ (z >> 30)) &* 0xBF58_476D_1CE4_E5B9
            z = (z ^ (z >> 27)) &* 0x94D0_49BB_1331_11EB
            return z ^ (z >> 31)
        }
    }

    private func motion(bed: Double = -0.67, wake: Double = 7, sofa: ClosedRange<Double>? = nil, table: Bool = false) -> [GravitySample] {
        var r = Dice(state: 1)
        var x = 0.1, y = 0.2, z = 0.97
        var movingUntil = 0
        var turn = at(bed) + 1_500
        return (from..<to).map { t in
            let asleep = t >= at(bed) && t < at(wake)
            if asleep, !table, t >= turn {
                movingUntil = t + Int.random(in: 20..<90, using: &r)
                turn = t + Int(1_500 * Double.random(in: 0.4..<1.6, using: &r))
                let a = Double.random(in: 0..<3, using: &r)
                x = sin(a) * 0.8
                z = cos(a) * 0.8
                y = 0.5
            }
            let noise: Double
            if asleep && table { noise = 0.0005 } else if asleep && t >= movingUntil { noise = 0.002 } else if !asleep, let sofa, t >= at(sofa.lowerBound), t < at(sofa.upperBound) {
                noise = Double.random(in: 0..<1, using: &r) < 0.10 ? 0.05 : 0.003
            } else { noise = 0.12 }
            let n = (0..<3).map { _ in Double.random(in: -noise..<noise, using: &r) }
            return GravitySample(ts: t, x: x + n[0], y: y + n[1], z: z + n[2])
        }
    }

    /// Forty seconds of pulse every `every` minutes, except while `away`.
    private func visits(_ every: Int, away: ClosedRange<Double>? = nil) -> [HRSample] {
        var r = Dice(state: 2)
        return stride(from: from, to: to, by: every * 60)
            .filter { t in away.map { t < at($0.lowerBound) || t >= at($0.upperBound) } ?? true }
            .flatMap { v in (v..<v + 40).map { HRSample(ts: $0, bpm: $0 >= at(bed) && $0 < at(wake) ? 54 + Int.random(in: -3..<6, using: &r) : 76 + Int.random(in: -8..<14, using: &r)) } }
    }

    private func detect(_ hr: [HRSample], _ g: [GravitySample]) -> [SleepSession] {
        SleepStager.detectSleep(hr: hr, rr: [], resp: [], gravity: g)
    }

    private func assertNight(_ hr: [HRSample], _ g: [GravitySample], line: UInt = #line) {
        let s = detect(hr, g)
        XCTAssertEqual(s.count, 1, line: line)
        guard let night = s.first else { return }
        XCTAssertEqual(Double(night.start - midnight) / 3_600, bed, accuracy: 0.35, line: line)
        XCTAssertEqual(Double(night.end - midnight) / 3_600, wake, accuracy: 0.35, line: line)
    }

    func testTheNightIsFoundWhateverTheTimeBetweenVisits() {
        let g = motion()
        for every in [10, 25, 40] { assertNight(visits(every), g) }
    }

    func testTheNightIsFoundWithThePhoneAwayOrNoPulseAtAll() {
        let g = motion()
        assertNight(visits(10, away: -1.0...7.1), g)
        assertNight([], g)
    }

    func testAStrapOnTheTableAllNightIsNotANight() {
        XCTAssertTrue(detect(visits(10, away: bed...wake), motion(table: true)).isEmpty)
    }

    func testTheSofaBeforeBedAndTheLieInAfterWakingAreNotSleep() {
        assertNight(visits(10), motion(sofa: -3.0...bed))
        assertNight(visits(10), motion(sofa: wake...8.5))
    }

    func testAStrapThatBanksBothKeepsTheOlderReadingOfAMissingPulse() {
        let g = motion()
        let p = SleepStager.Period(stage: "sleep", start: at(bed), end: at(wake))
        XCTAssertTrue(NightWear.hrComesWithMotion(p, g, (from..<to).map { HRSample(ts: $0, bpm: 60) }))
        XCTAssertFalse(NightWear.hrComesWithMotion(p, g, visits(10)))
    }

    func testADayWithoutDataDoesNotSwallowTheNightAfterIt() {
        let g = motion(bed: -11, wake: wake).filter { $0.ts < at(-10.5) || $0.ts >= at(0) }
        let hr = g.map(\.ts).filter { $0 % 600 < 40 }.map { HRSample(ts: $0, bpm: $0 < at(wake) ? 54 : 78) }
        let s = detect(hr, g)
        XCTAssertEqual(s.count, 1)
        guard let night = s.first else { return }
        XCTAssertEqual(Double(night.start - midnight) / 3_600, 0, accuracy: 0.35)
        XCTAssertEqual(Double(night.end - midnight) / 3_600, wake, accuracy: 0.35)
    }
}
