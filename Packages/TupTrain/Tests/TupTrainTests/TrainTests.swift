import XCTest
@testable import TupTrain

/// The strength workout's rules, without a screen or a strap. Twin of Android's TrainTest and ScoreTest.
final class TrainTests: XCTestCase {
    private static let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent().deletingLastPathComponent()
    /// The app ships this same file.
    private static let folder = root.appendingPathComponent("android/app/src/main/assets/train")
    private static let list = (try? Exercises.parse(Data(contentsOf: folder.appendingPathComponent("exercises.json")))) ?? []
    private let catalog = Catalog(TrainTests.list)
    private let bench = "bench-press"

    private func session(_ sets: Int...) -> Session {
        Session(id: "s", planId: "p", name: "Push", startedAt: 1_000_000, items: sets.map { LiveItem(exercise: bench, sets: $0, low: 8, high: 12, rest: 90, timed: false, weight: 40, reps: 10) })
    }

    // MARK: Days

    func testDaysCountLikeACalendar() {
        XCTAssertEqual(TrainDay(1970, 1, 1).number, 0)
        XCTAssertEqual(TrainDay(2026, 12, 21).weekday, 0)
        XCTAssertEqual((TrainDay(2024, 2, 28) + 1).key, "2024-02-29")
        XCTAssertEqual((TrainDay(2026, 12, 31) + 1).key, "2027-01-01")
        XCTAssertEqual(TrainDay("2026-03-01").map { $0 - 1 }?.key, "2026-02-28")
        XCTAssertNil(TrainDay("2026-02-30"))
        XCTAssertNil(TrainDay("hello"))
        for n in stride(from: -1000, to: 40_000, by: 37) { XCTAssertEqual(TrainDay(TrainDay(number: n).key)?.number, n) }
        XCTAssertEqual(TrainDay(date: TrainDay(2026, 12, 24).date), TrainDay(2026, 12, 24))
    }

    // MARK: Catalog

    func testEveryExerciseHasANameStepsAndAPicture() throws {
        XCTAssertGreaterThan(catalog.all.count, 700)
        let pictures = Set(try FileManager.default.contentsOfDirectory(atPath: Self.folder.appendingPathComponent("img").path))
        for e in catalog.all {
            XCTAssertFalse(e.namePt.isEmpty || e.nameEn.isEmpty || e.stepsPt.isEmpty || e.stepsEn.isEmpty, e.id)
            for end in [false, true] { XCTAssertTrue(pictures.contains(e.picture(end: end) + ".webp"), e.id) }
        }
        XCTAssertLessThanOrEqual(catalog.all.filter(\.groups.isEmpty).count, 1)
    }

    func testEveryLadderStepExists() {
        for l in Ladder.allCases { for s in l.steps { XCTAssertNotNil(catalog[s], s) } }
    }

    // MARK: Questions

    func testEveryAnswerMakesAWorkoutThatFits() throws {
        for goal in Goal.allCases { for place in PlanMaker.places(goal) { for level in 1...3 { for days in 2...6 { for minutes in [30, 45, 60, 75] {
            for pain in [[], [.knee], Pain.allCases] { for focus in [[], [Focus.chest, .legs]] {
                let a = Answers(goal: goal, place: place, level: level, pushUps: level, pullUps: level, weekdays: Array(0..<days), minutes: minutes, focus: focus, pain: pain)
                let made = try XCTUnwrap(PlanMaker.make(catalog.picked, a))
                XCTAssertEqual(made.days.map(\.weekday), Array(0..<days))
                XCTAssertEqual(Set(made.days.map { $0.title + $0.suffix }).count, days)
                for d in made.days {
                    XCTAssertGreaterThanOrEqual(d.items.count, pain.count == 3 ? 1 : 3, "\(a)")
                    XCTAssertEqual(d.items.count, Set(d.items.map(\.item.exercise)).count)
                    if minutes < 75 { XCTAssertLessThanOrEqual(d.minutes, minutes + 5, "\(a)") }
                    for m in d.items {
                        let e = try XCTUnwrap(catalog[m.item.exercise])
                        XCTAssertTrue(e.places.contains(place.code))
                        XCTAssertTrue(pain.allSatisfy { e.safeFor.contains($0.code) })
                    }
                }
            } }
        } } } } }
    }

    func testTheChosenDaysAreTheOnesTrained() throws {
        var a = Answers(goal: .muscle, place: .gym, level: 2, weekdays: [5, 1, 3], minutes: 60)
        let made = try XCTUnwrap(PlanMaker.make(catalog.picked, a))
        XCTAssertEqual(made.days.map(\.weekday), [1, 3, 5])
        XCTAssertFalse(made.needsGap)
        a.weekdays = [0, 6]
        XCTAssertEqual(PlanMaker.make(catalog.picked, a)?.needsGap, true)
        a.weekdays = [1]
        XCTAssertFalse(PlanMaker.complete(a))
        XCTAssertNil(PlanMaker.make(catalog.picked, a))
    }

    func testSwappingGivesAnotherExerciseInTheSameSlot() throws {
        let a = Answers(goal: .muscle, place: .gym, level: 2, weekdays: [0, 1, 3, 4], minutes: 60)
        let first = try XCTUnwrap(PlanMaker.make(catalog.picked, a)?.days[0].items.first { $0.options > 1 })
        let swapped = PlanMaker.make(catalog.picked, a, swaps: [first.slot: 1])?.days[0].items.first { $0.slot == first.slot }
        XCTAssertNotEqual(first.item.exercise, swapped?.item.exercise)
    }

    // MARK: Running

    func testATapEndsTheSetAndStartsTheRest() {
        let s = session(2).setDone(1_040_000)
        XCTAssertEqual(s.phase, .rest)
        XCTAssertEqual(s.restLeft(1_040_000), 90_000)
        XCTAssertEqual(s.done, [LiveSet(item: 0, weight: 40, reps: 10, start: 1_000_000, end: 1_040_000, counted: nil, assumed: true)])
        XCTAssertFalse(s.acceptsTap(1_042_000))
        XCTAssertTrue(s.acceptsTap(1_046_000))
        let next = s.startSet(s.restEnd)
        XCTAssertEqual(next.phase, .set)
        XCTAssertEqual(next.phaseStart, 1_130_000)
        XCTAssertEqual(next.setDone(1_170_000).phase, .complete)
    }

    func testASetDoneDuringTheRestCounts() {
        let s = session(3).setDone(1_040_000).setDone(1_100_000)
        XCTAssertEqual(s.setsDone, 2)
        XCTAssertEqual(s.done[1].start, 1_100_000)
    }

    func testTheNextExerciseComesAfterTheLastSet() {
        XCTAssertEqual(session(1, 2).setDone(1_040_000).current, 1)
        // One that was skipped comes back at the end.
        XCTAssertEqual(session(1, 1).goTo(1, 1_001_000).setDone(1_040_000).current, 0)
    }

    func testUndoGoesBackToTheSameSet() {
        let s = session(1, 1)
        XCTAssertEqual(s.setDone(1_040_000).undo(1_050_000), s)
    }

    func testTheStrapsCountGivesWayToThePerson() {
        let s = session(3).setDone(1_040_000)
        XCTAssertEqual(s.counted(0, 12).done[0].reps, 12)
        XCTAssertFalse(s.correctLast(reps: 9).done[0].assumed)
        XCTAssertEqual(s.correctLast(weight: 42.5).item?.weight, 42.5)
        XCTAssertTrue(s.correctLast(weight: 42.5).done[0].assumed)
    }

    func testSetsCanBeAddedAndRemoved() {
        let s = session(1).setDone(1_040_000)
        XCTAssertEqual(s.changeSets(0, by: 1, 1_050_000).phase, .set)
        XCTAssertEqual(s.changeSets(0, by: -1, 1_050_000).items[0].sets, 1)
        XCTAssertEqual(session(2).setDone(1_040_000).changeSets(0, by: -1, 1_041_000).phase, .complete)
    }

    func testARunningWorkoutSurvivesBeingSaved() {
        let s = session(3, 2).setDone(1_040_000).counted(0, 11).startSet(1_100_000).setWeight(52.5)
        XCTAssertEqual(Session(saved: s.saved), s)
        XCTAssertNil(Session(saved: Data("{broken".utf8)))
        XCTAssertNil(Session(saved: nil))
    }

    func testShorteningTheRestPastItsEndStartsTheSet() {
        let s = session(2).setDone(1_040_000)
        XCTAssertEqual(s.addRest(-15, 1_120_000).phase, .set)
        XCTAssertEqual(s.addRest(15, 1_041_000).restTotal, 105)
    }

    func testWhatIsSavedKeepsOrderAndRest() {
        let w = session(2).setDone(1_040_000).startSet(1_130_000).setDone(1_160_000).finished(at: 1_170_000)
        XCTAssertEqual(w.sets.map(\.index), [1, 2])
        XCTAssertEqual(w.sets.map(\.rest), [90, nil])
        XCTAssertEqual(w.sport(catalog), "Strength")
    }

    // MARK: Days and sums

    private func done(_ day: TrainDay, _ reps: Int..., weight: Double = 40, plan: String? = nil) -> DoneWorkout {
        let at = Int(day.date.timeIntervalSince1970) + 6 * 3600
        return DoneWorkout(id: day.key, planId: plan, name: "Push", start: at, end: at + 3_000, sets: reps.enumerated().map { i, r in
            DoneSet(exercise: bench, index: i + 1, weight: weight, reps: r, start: at + i * 100, end: at + i * 100 + 40, rest: 60)
        })
    }

    func testOneMarkedDayWinsOverTheWeek() {
        let monday = TrainDay(2026, 12, 21)
        var s = TrainSettings()
        s.week = [.workout("p")] + Array(repeating: .rest, count: 6)
        s.dates = [monday: .rest]
        s.ladders = ["push": 2]
        XCTAssertEqual(s.mark(monday), .rest)
        XCTAssertEqual(s.mark(monday + 7), .workout("p"))
        XCTAssertEqual(TrainSettings(json: s.json), s)
        XCTAssertEqual(TrainSettings(json: "nonsense"), TrainSettings())
        // The workout was deleted: the day is still for training.
        XCTAssertEqual(TrainData(settings: s).mark(monday + 7), .train)
    }

    func testTheWorkoutDoneLongestAgoComesNext() {
        let today = TrainDay(2026, 12, 23)
        let plans = ["a", "b", "c"].map { Plan(id: $0, name: $0, items: []) }
        XCTAssertEqual(TrainData(plans: plans, workouts: [done(today, 8, plan: "a"), done(today - 2, 8, plan: "b")]).nextPlan?.id, "c")
        XCTAssertEqual(TrainData(plans: plans, workouts: [done(today, 8, plan: "c"), done(today - 1, 8, plan: "a"), done(today - 2, 8, plan: "b")]).nextPlan?.id, "b")
        XCTAssertEqual(TrainData(plans: plans).nextPlan?.id, "a")
    }

    func testSecondaryMusclesCountHalf() throws {
        let sets = TrainMath.credit([ExerciseSets(try XCTUnwrap(catalog[bench]), 4)])
        XCTAssertEqual(sets[.chest]?.total, 4)
        XCTAssertEqual(sets[.triceps]?.total, 2)
    }

    func testTheWeightGoesUpOnlyWhenEverySetIsFull() throws {
        let e = try XCTUnwrap(catalog[bench])
        let item = PlanItem(exercise: bench, sets: 3, low: 8, high: 12, rest: 90)
        let day = TrainDay(2026, 12, 21)
        XCTAssertEqual(TrainMath.suggest([done(day, 12, 12, 12)], e, item, step: 2.5).weight, 42.5)
        XCTAssertEqual(TrainMath.suggest([done(day, 12, 12, 11)], e, item, step: 2.5).weight, 40)
        XCTAssertEqual(TrainMath.suggest([done(day, 12, 12)], e, item, step: 2.5).weight, 40)
        XCTAssertNil(TrainMath.suggest([], e, item, step: 2.5).last)
    }

    func testRecordsNeedSomethingToBeat() {
        let day = TrainDay(2026, 12, 21)
        let heavier = done(day + 1, 5, weight: 50)
        XCTAssertTrue(TrainMath.records(before: [], now: heavier.sets, catalog).isEmpty)
        XCTAssertEqual(TrainMath.records(before: [done(day, 10)], now: heavier.sets, catalog), [NewRecord(exercise: bench, kind: .weight, value: 50)])
        XCTAssertTrue(TrainMath.records(before: [done(day, 10)], now: done(day + 1, 12).sets, catalog).isEmpty)
    }

    func testAWeekStartsOnMonday() {
        let sunday = TrainDay(2026, 12, 20)
        let all = [done(sunday + 1, 8), done(sunday, 8)]
        XCTAssertEqual(TrainMath.inWeek(all, sunday + 3).count, 1)
        XCTAssertEqual(TrainMath.inWeek(all, sunday).map(\.day), [sunday])
    }

    // MARK: Movement

    /// Arm movements of `each` seconds with stillness around them.
    private func arm(_ reps: Int, _ each: Double) -> [Float] {
        var seed: UInt64 = 1
        func noise() -> Double {
            seed = seed &* 6_364_136_223_846_793_005 &+ 1_442_695_040_888_963_407
            return Double(seed >> 33) / Double(UInt64(1) << 31) * 2 - 1
        }
        let fs = MotionReader.rate
        let before = 4 * fs
        let moving = Int(Double(reps) * each * Double(fs))
        var out: [Float] = []
        for i in 0..<(before + moving + 2 * fs) {
            let t = Double(i - before) / Double(fs)
            let on = i >= before && i < before + moving
            let angle = on ? 0.9 * (1 - cos(2 * .pi * t / each)) / 2 : 0
            let turn = on ? 0.9 * .pi / each * sin(2 * .pi * t / each) * 57.3 : 0
            for (c, v) in [sin(angle), 0.1, cos(angle), turn, 0, turn * 0.2].enumerated() { out.append(Float(v + noise() * (c < 3 ? 0.03 : 4))) }
        }
        return out
    }

    func testRepetitionsAreCounted() throws {
        for reps in [5, 8, 10, 12, 15] { for each in [1.8, 2.5, 4.0] {
            let got = try XCTUnwrap(RepCounter.count(arm(reps, each)), "\(reps) x \(each)")
            XCTAssertTrue(((reps - 1)...(reps + 1)).contains(got.reps), "\(reps) x \(each): \(got.reps)")
        } }
    }

    func testStillnessIsNotCounted() { XCTAssertNil(RepCounter.count(arm(0, 2))) }

    func testMovementPacketsAreRead() throws {
        var frame = [UInt8](repeating: 0, count: 1928)
        func put(_ at: Int, _ v: Int16) { frame[at] = UInt8(truncatingIfNeeded: v); frame[at + 1] = UInt8(truncatingIfNeeded: v >> 8) }
        frame[0] = 0xAA
        put(1, 1924)
        frame[4] = 43
        for k in 0..<4 { frame[15 + k] = UInt8(truncatingIfNeeded: 1_766_000_000 >> (8 * k)) }
        for i in 0..<100 { put(489 + i * 2, 4096); put(692 + i * 2, -16384) }
        let s = try XCTUnwrap(MotionReader.read(frame))
        XCTAssertEqual(s.second, 1_766_000_000)
        XCTAssertEqual(s.values.count, 150)
        XCTAssertEqual(s.values[2], 1, accuracy: 1e-4)
        XCTAssertEqual(s.values[3], -1000, accuracy: 1e-2)
        put(1, 1928)
        XCTAssertNil(MotionReader.read(frame))
    }

    func testLostSecondsStayInTheirPlace() {
        func buffer(_ seconds: [Int]) -> MotionBuffer {
            var b = MotionBuffer()
            seconds.forEach { b.add(MotionSecond(second: $0, values: [Float](repeating: 0, count: 150)), $0 * 1000) }
            return b
        }
        XCTAssertEqual(buffer([10, 11, 12, 14, 15]).since(0)?.count, 6 * 150)
        XCTAssertNil(buffer([10, 11, 12, 14, 15]).since(13_000))
        XCTAssertNil(buffer([10, 14, 18, 22]).since(0))
    }

    // MARK: Score

    private let shoulders = Aim(.shoulders)
    private let side = Aim(.shoulders, .sideDelt)
    private let trained = Dictionary(uniqueKeysWithValues: Muscle.allCases.map { ($0, 10.0) })
    private var aims: [Aim] { MuscleGroup.allCases.map { Aim($0) } + Aim.Part.allCases.map { Aim($0.group, $0) } }

    func testTheRulesMakeTen() { XCTAssertEqual(Rule.allCases.map(\.most).reduce(0, +), 10) }

    func testEveryScoreStaysBetweenZeroAndTen() {
        for aim in aims { for level in 1...3 { for week in [[:], trained] { for e in catalog.all {
            guard let s = Scoring.score(e, aim, level: level, week: week) else { continue }
            XCTAssertTrue((0...10).contains(s.total), e.id)
            for (r, p) in s.points { XCTAssertTrue((0...r.most).contains(p), e.id) }
        } } } }
    }

    func testAnExerciseForTheMuscleBeatsOneThatOnlyHelpsIt() throws {
        let press = try XCTUnwrap(Scoring.score(XCTUnwrap(catalog["ohp"]), shoulders, level: 2, week: [:]))
        let bench = try XCTUnwrap(Scoring.score(XCTUnwrap(catalog["bench-press"]), shoulders, level: 2, week: [:]))
        XCTAssertEqual(press.total, 10)
        XCTAssertLessThan(bench.total, 8)
        XCTAssertNil(Scoring.score(try XCTUnwrap(catalog["leg-extension"]), shoulders, level: 2, week: [:]))
    }

    func testAPartOfTheShoulderHasItsOwnBest() throws {
        let list = Scoring.rank(catalog.all, side, place: .gym, level: 2, week: [:]).map(\.exercise)
        XCTAssertEqual(list.first?.primary.first, .sideDelt)
        XCTAssertLessThan(try XCTUnwrap(list.firstIndex { $0.id == "lateral-raise" }), try XCTUnwrap(list.firstIndex { $0.id == "ohp" }))
    }

    func testWhatIsMissingThisWeekGoesUp() throws {
        let raise = try XCTUnwrap(catalog["lateral-raise"])
        let fresh = try XCTUnwrap(Scoring.score(raise, side, level: 1, week: [:]))
        let done = try XCTUnwrap(Scoring.score(raise, side, level: 1, week: [.sideDelt: 6]))
        XCTAssertEqual(fresh.total - done.total, 1)
        XCTAssertTrue(done.missing.isEmpty)
        // The front of the shoulder does not make up for the side.
        XCTAssertEqual(Scoring.score(raise, side, level: 1, week: [.frontDelt: 20]), fresh)
    }

    func testTheListFitsThePlaceAndTheLevel() {
        for place in Place.allCases { for level in 1...3 {
            for r in Scoring.rank(catalog.all, shoulders, place: place, level: level, week: [:]) {
                XCTAssertTrue(r.exercise.doable(at: place) && r.exercise.level <= level, r.id)
            }
        } }
    }

    func testPainSendsExercisesToTheEndWithAWarning() {
        let list = Scoring.rank(catalog.all, shoulders, place: .gym, level: 2, week: [:], pain: [.shoulder])
        XCTAssertEqual(list.map(\.score.comfort), list.map(\.score.comfort).sorted())
        XCTAssertEqual(list.first { $0.id == "ohp" }?.score.comfort, .bothers)
        XCTAssertEqual(list.first?.score.comfort, .fine)
    }

    func testAnAimSurvivesAsText() {
        for a in aims { XCTAssertEqual(Aim(text: a.text), a) }
        XCTAssertNil(Aim(text: ""))
        XCTAssertNil(Aim(text: nil))
        XCTAssertNil(Aim(text: "NOSE"))
    }

    // MARK: The person's own

    private let towel = OwnExercise(id: "own-1", name: "Toalha | \"lado\"", main: .sideDelt, helps: [.trapezius], weighted: false, timed: true)

    func testOwnExercisesAndChoicesSurviveBeingStored() {
        var s = TrainSettings()
        s.place = .bar
        s.level = 3
        s.pain = [.knee]
        s.favorites = ["ohp"]
        var gone = towel
        gone.id = "own-2"
        gone.gone = true
        s.own = [towel, gone]
        XCTAssertEqual(TrainSettings(json: s.json), s)
        // Choices saved by an older version have none of this.
        var plain = TrainSettings()
        plain.rest = 60
        XCTAssertEqual(TrainSettings(json: #"{"rest":60}"#), plain)
    }

    func testAnOwnExerciseIsInTheListAndGetsAScore() {
        let now = catalog.with([towel])
        XCTAssertEqual(now["own-1"]?.name, towel.name)
        XCTAssertEqual(Scoring.rank(now.all, side, place: .floor, level: 1, week: [:]).first(where: \.exercise.own)?.score.total, 7.5)
        var gone = towel
        gone.gone = true
        let after = now.with([gone])
        XCTAssertFalse(after.all.contains(where: \.own))
        XCTAssertNotNil(after["own-1"])
        XCTAssertNil(after.with([])["own-1"])
        XCTAssertEqual(after.with([]).all.count, 708)
    }
}
