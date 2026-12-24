import WhoopStore
import XCTest
@testable import StrandAnalytics

/// Twin of the Android MorningCheckTest.
final class MorningCheckTests: XCTestCase {
    private let today = "2026-12-22"
    private let cal: Calendar = {
        var c = Calendar(identifier: .gregorian)
        c.timeZone = TimeZone(identifier: "America/Sao_Paulo")!
        return c
    }()

    private func ts(_ h: Int, _ m: Int = 0, back: Int = 0) -> Int {
        Int(cal.date(from: DateComponents(year: 2026, month: 12, day: 22 - back, hour: h, minute: m))!.timeIntervalSince1970)
    }
    private func block(_ a: Int, _ b: Int, edited: Bool = false) -> CachedSleepSession {
        CachedSleepSession(startTs: a, endTs: b, efficiency: nil, restingHr: nil, avgHrv: nil, stagesJSON: nil, userEdited: edited)
    }
    private var start: Int { ts(23, 18, back: 1) }
    private var end: Int { ts(7, 5) }
    private var evening: Int { ts(18, 0, back: 1) }
    private var before: [CachedSleepSession] { (1...10).map { block(ts(23, 20, back: $0 + 1), ts(7, 0, back: $0)) } }
    private func heart(_ a: Int, _ b: Int) -> [Int] { Array(stride(from: a, through: b, by: 600)) }

    private func ask(_ now: Int, night: [CachedSleepSession]? = nil, heart h: [Int]? = nil, sync: Int?? = .none, pending: Bool = false,
                     past: [CachedSleepSession]? = nil) -> MorningCheck.Night? {
        let lastSync: Int? = sync ?? (now - 60)
        return MorningCheck.night((past ?? before) + (night ?? [block(start, end)]),
                                  strap: .init(heart: h ?? heart(evening, now), lastSyncAt: lastSync, pendingSync: pending),
                                  now: now, calendar: cal, midsleep: nil)
    }

    func testAsksAsSoonAsThePersonIsUpAndTheStrapHasSentTheNight() {
        let n = ask(ts(7, 10))!
        XCTAssertEqual([n.start, n.end], [start, end])
        XCTAssertFalse(n.doubtful)
        XCTAssertTrue(n.found)
        XCTAssertNotNil(ask(ts(12)))
        XCTAssertNil(ask(ts(19, 10)))
    }

    func testWaitsForTheStrap() {
        XCTAssertNil(ask(ts(7, 10), pending: true))
        XCTAssertNil(ask(ts(7, 10), heart: heart(evening, ts(5)), sync: .some(ts(5))))
        XCTAssertNil(ask(ts(7, 10), heart: [], sync: .some(nil)))
    }

    func testALookAtThePhoneInTheMiddleOfTheNightIsNotWakingUp() {
        XCTAssertNil(ask(ts(3, 10), night: [block(start, ts(3))]))
        XCTAssertNotNil(ask(ts(5, 40), night: [block(start, ts(5, 30))]))
    }

    func testANapIsNotAMorning() { XCTAssertNil(ask(ts(15), night: [block(ts(13), ts(14))])) }

    func testANightSplitByGettingUpIsOneNight() {
        let n = ask(ts(7, 10), night: [block(start, ts(3)), block(ts(3, 40), end)])!
        XCTAssertEqual([n.start, n.end], [start, end])
        XCTAssertEqual(n.blocks.count, 2)
    }

    func testANightWithHardlyAnyPulseIsAskedAboutUnlessAlreadyCorrected() {
        let far = heart(evening, start) + heart(end, ts(7, 10))
        XCTAssertTrue(ask(ts(7, 10), heart: far)!.doubtful)
        XCTAssertFalse(ask(ts(7, 10), night: [block(start, end, edited: true)], heart: far)!.doubtful)
        XCTAssertTrue(ask(ts(7, 10), night: [block(ts(3, 30), end)])!.doubtful)
    }

    func testMuchEarlierThanUsualWithNoPulseToProveItIsAskedAbout() {
        let early = ts(20, 30, back: 1)
        XCTAssertTrue(ask(ts(7, 10), night: [block(early, end)], heart: heart(ts(23, 0, back: 1), ts(7, 10)))!.doubtful)
        XCTAssertFalse(ask(ts(7, 10), night: [block(early, end)])!.doubtful)
    }

    func testAMissingNightOpensWithTheUsualTimes() {
        let n = ask(ts(8), night: [])!
        XCTAssertFalse(n.found)
        XCTAssertTrue(n.doubtful)
        XCTAssertEqual([n.start, n.end], [ts(23, 20, back: 1), ts(7)])
        XCTAssertNil(ask(ts(7, 20), night: []))
        XCTAssertNil(ask(ts(14), night: []))
        XCTAssertNil(ask(ts(8), night: [], sync: .some(ts(6))))
        XCTAssertNil(ask(ts(8), night: [], heart: [], past: []))
    }

    func testAnswersOpenAsTheyWereTheLastTime() {
        let ate = MorningCheck.questions[0], alcohol = MorningCheck.questions[1]
        func e(_ back: Int, _ q: String, _ yes: Bool) -> JournalEntry { JournalEntry(day: DayKey.shift(today, -back), question: q, answeredYes: yes, notes: nil) }
        let a = MorningCheck.answers([e(3, ate, true), e(1, ate, false), e(2, alcohol, true), e(0, ate, true)], today: today)
        XCTAssertEqual(a.yes, [false, true, false, false, false])
        XCTAssertEqual(a.from, "2026-12-21")
        XCTAssertNil(MorningCheck.answers([], today: today).from)
    }

    func testAnEffectNeedsFiveDaysOnEachSide() {
        let ate = MorningCheck.questions[0], alcohol = MorningCheck.questions[1]
        var recovery: [String: Double] = [:]
        var rows: [JournalEntry] = []
        for d in 0...19 {
            let day = DayKey.shift(today, -d)
            recovery[day] = d % 3 == 0 ? 50 : 70
            rows.append(JournalEntry(day: day, question: alcohol, answeredYes: d % 3 == 0, notes: nil))
            rows.append(JournalEntry(day: day, question: ate, answeredYes: d < 3, notes: nil))
        }
        rows.append(JournalEntry(day: DayKey.shift(today, -120), question: ate, answeredYes: true, notes: nil))
        let h = MorningCheck.habits(rows, outcome: recovery, today: today)
        XCTAssertEqual(h[0].question, alcohol)
        XCTAssertEqual(h[0].delta!, -20, accuracy: 0.001)
        XCTAssertEqual(h[0].withIt!, 50, accuracy: 0.001)
        XCTAssertEqual(h[0].withoutIt!, 70, accuracy: 0.001)
        XCTAssertEqual(h[1], MorningCheck.Habit(question: ate, yes: 3, no: 17, withIt: nil, withoutIt: nil))
        XCTAssertEqual(h[1].missingYes, 2)
        XCTAssertEqual(h.count, 5)
        XCTAssertTrue(MorningCheck.habits(rows, outcome: [:], today: today).allSatisfy { $0.yes + $0.no == 0 })
    }
}
