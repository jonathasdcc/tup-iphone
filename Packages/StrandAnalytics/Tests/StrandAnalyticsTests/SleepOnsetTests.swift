import WhoopProtocol
import XCTest
@testable import StrandAnalytics

/// The start of the sleep: after lying down, and not after a silence in the recording.
final class SleepOnsetTests: XCTestCase {
    private let midnight = 1_749_513_600
    private func at(_ h: Int, _ m: Int) -> Int { midnight + h * 3_600 + m * 60 }
    private var down: Int { at(0, 55) }
    private var asleep: Int { at(1, 17) }
    private var up: Int { at(6, 1) }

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

    /// Up and about until `down`, then still but fidgeting until `asleep`, then asleep until `up`.
    private func gravity(_ silent: (Int) -> Bool = { _ in false }) -> [GravitySample] {
        var dice = Dice(state: 3)
        var turn = asleep + 25 * 60, angle = 0.3
        var out: [GravitySample] = []
        for t in at(-3, 0)..<at(9, 0) {
            let sleeping = t >= asleep && t < up
            if sleeping && t == turn { angle += 0.9; turn += 30 * 60 }
            let noise = sleeping ? 0.002 : t >= down && t < asleep ? (Double.random(in: 0..<1, using: &dice) < 0.30 ? 0.05 : 0.002) : 0.12
            let (a, b, c) = (Double.random(in: -noise...noise, using: &dice), Double.random(in: -noise...noise, using: &dice), Double.random(in: -noise...noise, using: &dice))
            if !silent(t) { out.append(GravitySample(ts: t, x: sin(angle) + a, y: b, z: cos(angle) + c)) }
        }
        return out
    }
    private func pulse(_ silent: (Int) -> Bool = { _ in false }) -> [HRSample] {
        var dice = Dice(state: 4)
        return (at(-3, 0)..<at(9, 0)).filter { !silent($0) }.map { t in
            HRSample(ts: t, bpm: (t >= asleep && t < up ? 54 : t >= down && t < asleep ? 64 : 80) + Int.random(in: -2...2, using: &dice))
        }
    }
    private func night(_ silent: (Int) -> Bool = { _ in false }) throws -> SleepSession {
        let found = SleepStager.detectSleep(hr: pulse(silent), rr: [], resp: [], gravity: gravity(silent), useSleepStagerV2: true)
        XCTAssertEqual(found.count, 1)
        return try XCTUnwrap(found.first)
    }
    private func assertAt(_ expected: Int, _ actual: Int, _ minutes: Double, line: UInt = #line) {
        XCTAssertEqual(Double(expected - midnight) / 60, Double(actual - midnight) / 60, accuracy: minutes, line: line)
    }

    func testLyingStillAwakeIsNotSleepYet() throws {
        assertAt(asleep, SleepOnset.find(start: down, end: up, gravity: gravity(), hr: pulse(), keep: 0), 5)
        let s = try night()
        assertAt(asleep, s.start, 5)
        assertAt(up, s.end, 10)
    }
    func testAStartAlreadyAsleepStays() {
        assertAt(asleep + 3_600, SleepOnset.find(start: asleep + 3_600, end: up, gravity: gravity(), hr: pulse(), keep: 0), 1)
    }
    func testWithoutAPulseTheMovementDecides() {
        assertAt(asleep, SleepOnset.find(start: down, end: up, gravity: gravity(), hr: [], keep: 0), 5)
    }
    func testWithoutReadingsOrRoomNothingMoves() {
        XCTAssertEqual(down, SleepOnset.find(start: down, end: up, gravity: [], hr: [], keep: 0))
        XCTAssertEqual(down, SleepOnset.find(start: down, end: down + 600, gravity: gravity(), hr: pulse(), keep: 600))
        XCTAssertEqual(down, SleepOnset.find(start: down, end: down + 60, gravity: gravity(), hr: pulse(), keep: 0))
    }
    /// An hour without data half an hour after falling asleep: the night began only at 2:45.
    func testASilenceEarlyInTheNightDoesNotMoveItsStart() throws {
        let s = try night { $0 >= at(1, 48) && $0 < at(2, 45) }
        assertAt(asleep, s.start, 6)
        assertAt(up, s.end, 10)
    }
    func testShortVisitsAllNightStillFindTheStart() throws {
        let s = try night { ($0 - midnight + 90_000) % 900 > 210 }
        assertAt(asleep, s.start, 16)
        assertAt(up, s.end, 16)
    }
    func testWalkingAboutBeforeTheNightIsNotJoinedToIt() {
        func run(_ a: Int, _ b: Int) -> SleepStager.Period { .init(stage: "sleep", start: a, end: b) }
        func same(_ a: [SleepStager.Period], _ b: [SleepStager.Period], line: UInt = #line) {
            XCTAssertEqual(a.map { [$0.start, $0.end] }, b.map { [$0.start, $0.end] }, line: line)
        }
        let runs = [run(at(0, 0), at(0, 30)), run(at(1, 30), up)]
        let dense = stride(from: at(0, 0), to: up, by: 10).map { GravitySample(ts: $0, x: 0, y: 0, z: 1) }
        let holed = dense.filter { $0.ts < at(0, 30) || $0.ts >= at(1, 30) }
        same(runs, NightWear.joinAcrossSilence(runs, dense, [], tzOffsetSeconds: 0) { _ in true })
        same([run(at(0, 0), up)], NightWear.joinAcrossSilence(runs, holed, [], tzOffsetSeconds: 0) { _ in true })
        same(runs, NightWear.joinAcrossSilence(runs, holed, [(at(0, 40), at(1, 0))], tzOffsetSeconds: 0) { _ in true })
        same(runs, NightWear.joinAcrossSilence(runs, holed, [], tzOffsetSeconds: 0) { _ in false })
    }
    func testTimesSetByHandAreAsleepAtBothEnds() {
        func seg(_ a: Int, _ b: Int, _ s: String) -> StageSegment { StageSegment(start: a, end: b, stage: s) }
        let raw = [seg(0, 600, "wake"), seg(600, 3_000, "deep"), seg(3_000, 3_300, "wake"), seg(3_300, 6_000, "rem"), seg(6_000, 6_600, "wake")]
        XCTAssertEqual(EditedNight.asleepAtEnds(raw).map(\.stage), ["light", "deep", "wake", "rem", "light"])
        XCTAssertEqual(EditedNight.asleepAtEnds(raw, openStart: false).first?.stage, "wake")
        XCTAssertEqual(EditedNight.asleepAtEnds(raw, openEnd: false).last?.stage, "wake")
        XCTAssertEqual(EditedNight.asleepAtEnds([seg(0, 60, "wake")]).map(\.stage), ["wake"])
    }
}
