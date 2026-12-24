import XCTest
@testable import TupTrain

/// Twin of Android's AwardsTest.
final class AwardsTests: XCTestCase {
    private typealias Award = Awards.Award
    private typealias Day = Awards.Day
    private typealias Facts = Awards.Facts
    private let sp = TimeZone(identifier: "America/Sao_Paulo") ?? .current
    private let today = TrainDay(2026, 12, 23)

    /// One day for each of the last `n`, oldest first; the block gets how many days ago it was.
    private func last(_ n: Int, _ make: (Int, inout Day) -> Void) -> [Day] {
        (0..<n).reversed().map { i in var d = Day(today - i); make(i, &d); return d }
    }
    private func day(_ back: Int, _ make: (inout Day) -> Void) -> Day { var d = Day(today - back); make(&d); return d }
    private func of(_ a: Award, _ f: Facts) -> Awards.Progress { Awards.all(f).first { $0.award == a }! }
    private func of(_ a: Award, _ days: [Day]) -> Awards.Progress { of(a, Facts(today: today, days: days, zone: sp)) }
    private func check(_ a: Award, _ days: [Day], _ value: Int, _ on: TrainDay?, line: UInt = #line) {
        let p = of(a, days)
        XCTAssertEqual(p.value, value, "\(a) value", line: line)
        XCTAssertEqual(p.on, on, "\(a) day", line: line)
    }

    func testSeventySixAwardsEachWithItsPicture() {
        XCTAssertEqual(Award.allCases.count, 76)
        var root = URL(fileURLWithPath: #filePath)
        for _ in 0..<5 { root.deleteLastPathComponent() }
        let dir = root.appendingPathComponent("android/app/src/main/assets/awards").path
        func there(_ n: String) -> Bool { FileManager.default.fileExists(atPath: "\(dir)/\(n).webp") }
        for a in Award.allCases {
            XCTAssertTrue(there(a.key), a.key)
            if a.family != .surprise { XCTAssertTrue(there("\(a.key)-off"), a.key) }
        }
        XCTAssertTrue(there("mystery"))
    }

    func testNobodyStartsWithAnAward() {
        for p in Awards.all(Facts(today: today)) { XCTAssertEqual(p.value, 0, "\(p.award)"); XCTAssertNil(p.on, "\(p.award)") }
        for p in Awards.all(Facts(today: today, days: [Day(today)])) { XCTAssertNil(p.on, "\(p.award)") }
    }

    func testDaysAddUpAndKeepTheDayTheyWereReached() {
        let d = last(12) { i, d in d.recovery = i % 2 == 0 ? 80 : 50 }
        check(.rec1, d, 1, today - 10)
        check(.rec2, d, 6, nil)
        check(.con1, last(20) { i, d in d.worn = i % 2 == 0 }, 7, today - 6)
    }

    func testARowBreaksOnAMissButNotOnADayThatHasNotEnded() {
        check(.rec5, last(5) { i, d in d.recovery = i == 2 ? 40 : 70 }, 2, nil)
        check(.rec5, last(3) { i, d in d.recovery = i == 0 ? nil : 70 }, 2, nil)
        check(.rec5, last(4) { i, d in d.recovery = i < 2 ? nil : 70 }, 0, nil)
        check(.rec5, last(9) { i, d in d.recovery = i < 5 ? 40 : 70 }, 3, today - 6)
    }

    func testRecoveryGoesByTheFigureOnScreen() {
        check(.rec1, [day(0) { $0.recovery = 66.6 }], 1, today)
        check(.rec1, [day(0) { $0.recovery = 66.4 }], 0, nil)
        check(.rec7, [day(1) { $0.recovery = 82 }, day(0) { $0.recovery = 70 }], 82, nil)
        check(.rec8, [day(2) { $0.recovery = 20 }, day(1) { $0.recovery = 50 }, day(0) { $0.recovery = 70 }], 1, today)
        check(.rec8, [day(3) { $0.recovery = 20 }, day(0) { $0.recovery = 70 }], 0, nil)
    }

    func testAFullNightIsThePersonsOwnNeed() {
        check(.sono2, [day(0) { $0.sleepMin = 450; $0.needMin = 440 }], 1, today)
        check(.sono2, [day(0) { $0.sleepMin = 450 }], 0, nil)
        check(.sono8, [day(0) { $0.deepMin = 74 }], 74, nil)
    }

    func testAlmostTheSameBedtime() {
        check(.sono7, last(7) { i, d in d.bedMin = 660 + (i % 2 == 0 ? 25 : 0) }, 7, today)
        check(.sono7, last(7) { i, d in d.bedMin = i == 3 ? 760 : 660 }, 3, nil)
        check(.sono7, last(8) { i, d in d.bedMin = i == 2 ? nil : 660 }, 2, nil)
    }

    func testHeartAwardsNeedAUsualAWholeMonthOrThirtyNights() {
        check(.cor2, [day(0) { $0.resting = 50 }], 0, nil)
        check(.cor2, [day(0) { $0.resting = 50; $0.restingUsual = 52 }], 1, today)
        let months = last(53) { _, d in
            let november = d.day.parts.month == 11
            d.resting = november ? 55 : 52
            d.hrv = november ? 60 : 64
        }
        check(.cor3, months, 0, nil)   // December is not over
        let later = Facts(today: TrainDay(2027, 1, 2), days: months)
        XCTAssertEqual(of(.cor3, later).on, TrainDay(2026, 12, 31))
        XCTAssertEqual(of(.cor5, later).on, TrainDay(2026, 12, 31))
        check(.cor6, last(30) { i, d in d.resting = 60 - Double(30 - i) * 0.1 }, 30, nil)
        check(.cor6, last(32) { i, d in d.resting = i == 0 ? 49 : 52 }, 30, today)
    }

    func testStepsByDayInARowAndInDistance() {
        check(.pas1, [day(0) { $0.steps = 8_900 }], 8_900, nil)
        check(.pas3, last(7) { _, d in d.steps = 8_000 }, 7, today)
        // 1.70 m gives 0.7055 m a step: 42 km is 59,533 steps.
        check(.pas4, last(6) { _, d in d.steps = 10_000 }, 42, today)
        check(.pas4, last(5) { _, d in d.steps = 10_000 }, 35, nil)
        check(.pas6, last(200) { _, d in d.steps = 12_000 }, 1_000_000, today - 116)
    }

    func testEffortOnTargetWaitsForTheEndOfTheDayAndRewardsALightRedDay() {
        func on(_ back: Int, _ effort: Double) -> Day { day(back) { $0.recovery = 70; $0.effort = effort; $0.aim = 14...18 } }
        check(.esf3, [on(1, 15)], 1, today - 1)
        check(.esf3, [on(0, 15)], 0, nil)
        check(.esf3, [on(1, 19)], 0, nil)
        check(.esf8, [day(1) { $0.recovery = 20; $0.effort = 6 }], 1, today - 1)
        check(.esf8, [day(1) { $0.recovery = 20; $0.effort = 12 }], 0, nil)
        check(.esf8, [day(1) { $0.recovery = 20 }], 0, nil)
    }

    func testStrongMinutesOverSevenDaysAndWeeksInARow() {
        check(.esf5, last(10) { _, d in d.strong = 20 }, 140, nil)
        check(.esf5, last(10) { i, d in d.strong = i >= 7 ? 60 : 0 }, 150, today - 7)
        // today is a Wednesday, so four whole weeks end on Sunday the 20th.
        check(.esf6, last(31) { _, d in d.strong = 22 }, 4, TrainDay(2026, 12, 20))
        check(.esf6, last(17) { _, d in d.strong = 22 }, 2, nil)
    }

    func testTrainingCountsGymWorkoutsOnly() {
        func w(_ back: Int, gym: Bool = true, groups: Set<MuscleGroup> = [], record: Bool = false) -> Awards.Workout {
            Awards.Workout(day: today - back, hour: 18, gym: gym, kg: 2_000, record: record, groups: groups)
        }
        func f(_ w: [Awards.Workout]) -> Facts { Facts(today: today, workouts: w, zone: sp) }
        XCTAssertNil(of(.tre1, f([w(1, gym: false)])).on)
        XCTAssertEqual(of(.tre1, f([w(1)])).on, today - 1)
        XCTAssertEqual(of(.tre4, f([w(3), w(2), w(1)])).on, today - 1)
        XCTAssertEqual(of(.tre4, f([w(3), w(2)])).value, 4_000)
        XCTAssertEqual(of(.tre6, f([w(2), w(1, record: true)])).on, today - 1)
        let half = Set(MuscleGroup.withGoal.prefix(5)), rest = Set(MuscleGroup.withGoal.dropFirst(5))
        XCTAssertEqual(of(.tre7, f([w(6, groups: half), w(1, groups: rest)])).on, today - 1)
        XCTAssertEqual(of(.tre7, f([w(8, groups: half), w(1, groups: rest)])).value, 5)
        XCTAssertNil(of(.tre7, f([w(8, groups: half), w(1, groups: rest)])).on)
        XCTAssertEqual(of(.tre8, f((0...30).map { w($0) })).on, TrainDay(2026, 12, 20))
    }

    func testAnswersAndNights() {
        let none = [0: false, 1: false, 2: false, 3: true]
        check(.hab3, last(7) { _, d in d.answers = none }, 7, today)
        check(.hab6, last(7) { _, d in d.answers = none }, 0, nil)
        check(.hab3, last(7) { i, d in if i != 3 { d.answers = none } }, 3, nil)
        check(.con12, last(23) { _, d in d.ownNight = true }, 23, nil)
        check(.con12, last(23) { i, d in d.ownNight = i != 5 }, 0, nil)
        check(.con12, last(53) { _, d in d.ownNight = true }, 30, TrainDay(2026, 11, 30))
    }

    func testSurprises() {
        check(.sur1, [day(1) { $0.recovery = 75; $0.sleepMin = 480; $0.effort = 15; $0.aim = 14...18 }], 1, today - 1)
        let sunday = day(3) { $0.sleepMin = 500; $0.effort = 5 }
        check(.sur3, [sunday], 1, today - 3)
        XCTAssertNil(of(.sur3, Facts(today: today, days: [sunday], workouts: [.init(day: today - 3, hour: 10, gym: false)])).on)
        var d = Day(TrainDay(2026, 11, 13))
        d.recovery = 80
        check(.sur6, [d], 1, TrainDay(2026, 11, 13))
        d.day = TrainDay(2026, 12, 13)
        check(.sur6, [d], 0, nil)
        let slept = day(0) { $0.sleepMin = 480 }
        XCTAssertEqual(of(.sur7, Facts(today: today, days: [slept], workouts: [.init(day: today, hour: 7, gym: false)])).on, today)
        XCTAssertNil(of(.sur7, Facts(today: today, days: [slept], workouts: [.init(day: today, hour: 8, gym: false)])).on)
        check(.sur8, [day(1) { $0.steps = 8_558 }], 1, today - 1)
        check(.sur8, [day(0) { $0.steps = 8_558 }], 0, nil)
        XCTAssertFalse(Awards.mirrored(858)); XCTAssertFalse(Awards.mirrored(8_559)); XCTAssertTrue(Awards.mirrored(12_321))
        XCTAssertEqual(of(.sur4, Facts(today: today, yearsYounger: [today - 1: 0.9, today: 1])).on, today)
    }

    /// Known full moons (UTC): 2026-01-03 10:03, 2026-03-03 11:38, 2026-12-24 01:28.
    func testFullMoonNightsInLocalTime() throws {
        let utc = try XCTUnwrap(TimeZone(identifier: "UTC"))
        XCTAssertTrue(Awards.fullMoonNight(TrainDay(2026, 1, 3), utc))
        XCTAssertFalse(Awards.fullMoonNight(TrainDay(2026, 1, 4), utc))
        XCTAssertTrue(Awards.fullMoonNight(TrainDay(2026, 3, 3), utc))
        XCTAssertTrue(Awards.fullMoonNight(TrainDay(2026, 12, 24), sp))
        XCTAssertFalse(Awards.fullMoonNight(TrainDay(2026, 12, 23), sp))
        let nights = (0..<365).filter { Awards.fullMoonNight(TrainDay(2027, 1, 1) + $0, sp) }.count
        XCTAssertTrue((12...13).contains(nights), "\(nights)")
    }

    func testWhatWasEarnedIsKept() {
        let now = [Awards.Progress(award: .rec1, value: 0, on: nil), .init(award: .rec2, value: 10, on: today), .init(award: .rec3, value: 30, on: nil)]
        let read = AwardsRead(AwardsRead.withKept(now, [.rec1: (today - 9, .shown)]), training: false)
        XCTAssertEqual(read.items.map(\.on), [today - 9, today, nil])
        XCTAssertEqual(read.fresh.map(\.award), [.rec2])
        XCTAssertTrue(read.unvisited)
        XCTAssertEqual(read.closest.map(\.award), [.rec3])
        XCTAssertEqual(read.after(.rec2)?.award, .rec3)
    }
}
