import Foundation
import WhoopStore

/// The questions asked once on waking: whether it is time to ask, which night they sit under, and the answers
/// they open with. Pure rules; reading the store and drawing are the callers'. Twin of the Kotlin `MorningCheck`.
///
/// A night is shown as found unless there is a reason to doubt it. Then the same page asks for its times, filled
/// in already, so that a night the strap could not close is still right after one tap.
public enum MorningCheck {

    /// Journal keys, in the order asked. They are data and never translated.
    public static let questions = [
        "Did you eat close to bedtime?",
        "Did you drink any alcohol?",
        "Did you have caffeine late in the day?",
        "Did you view a screen in bed?",
        "Did you feel stressed?",
    ]

    /// `asleepMin` is time asleep, so it can be shorter than the span. `doubtful` asks for the times; `found` is
    /// false for the usual times.
    public struct Night: Equatable {
        public let start: Int
        public let end: Int
        public let asleepMin: Double
        public let doubtful: Bool
        public let blocks: [CachedSleepSession]
        public let found: Bool
        public init(start: Int, end: Int, asleepMin: Double, doubtful: Bool, blocks: [CachedSleepSession], found: Bool) {
            self.start = start; self.end = end; self.asleepMin = asleepMin; self.doubtful = doubtful; self.blocks = blocks; self.found = found
        }
    }

    /// The usual bedtime and wake time in minutes of the day.
    public struct Usual: Equatable, Sendable {
        public let bed: Int
        public let wake: Int
    }

    /// What the strap has said so far. `heart` is every moment with heart rate since yesterday evening.
    public struct Strap: Equatable, Sendable {
        public let heart: [Int]
        public let lastSyncAt: Int?
        public let pendingSync: Bool
        public init(heart: [Int], lastSyncAt: Int?, pendingSync: Bool) {
            self.heart = heart; self.lastSyncAt = lastSyncAt; self.pendingSync = pendingSync
        }
    }

    private static let hour = 3_600
    private static let mainNight = 3 * 3_600
    private static let askWithin = 12 * 3_600
    /// Opening the app this long before the usual wake time is a glance in the middle of the night.
    private static let early = 5 * 3_600 / 2
    private static let fullNight = 6 * 3_600
    /// A sync this fresh came with the person already up and holding the phone.
    private static let freshSync = 20 * 60
    private static let nightClosed = 30 * 60
    /// With no night found, the page waits this long past the usual wake time, and gives up after `latestGuess`.
    private static let earliestGuess = 45 * 60
    private static let latestGuess = 6 * 3_600

    private static func span(_ s: CachedSleepSession) -> Int { s.endTs - s.effectiveStartTs }
    private static func median(_ v: [Int]) -> Int { v.sorted()[v.count / 2] }
    private static func wrap(_ v: Int) -> Int { ((v % 1_440) + 1_440) % 1_440 }
    private static func minute(_ ts: Int, _ cal: Calendar) -> Int {
        let c = cal.dateComponents([.hour, .minute], from: Date(timeIntervalSince1970: Double(ts)))
        return (c.hour ?? 0) * 60 + (c.minute ?? 0)
    }
    private static func midnight(_ ts: Int, _ cal: Calendar) -> Date { cal.startOfDay(for: Date(timeIntervalSince1970: Double(ts))) }

    /// Learned from the last two weeks of main nights before today; 23:00 to 7:00 until there are three.
    public static func usual(_ sessions: [CachedSleepSession], now: Int, calendar cal: Calendar) -> Usual {
        let today = midnight(now, cal)
        let since = cal.date(byAdding: .day, value: -14, to: today) ?? today
        var byDay: [Date: (start: Int, end: Int)] = [:]
        for s in sessions where span(s) >= mainNight {
            let d = midnight(s.endTs, cal)
            if d >= today || d < since { continue }
            let kept = byDay[d] ?? (s.effectiveStartTs, s.endTs)
            byDay[d] = (min(kept.start, s.effectiveStartTs), max(kept.end, s.endTs))
        }
        if byDay.count < 3 { return Usual(bed: 23 * 60, wake: 7 * 60) }
        // Counted from noon, so half past midnight is later than eleven, not earlier.
        let bed = median(byDay.values.map { wrap(minute($0.start, cal) + 720) })
        return Usual(bed: wrap(bed + 720), wake: median(byDay.values.map { minute($0.end, cal) }))
    }

    /// The night to ask about at `now`, or nil while it is not time: nobody is up yet, the strap is still sending
    /// the night, or it is too late in the day. `midsleep` is the learned middle of the sleep.
    public static func night(_ sessions: [CachedSleepSession], strap: Strap, now: Int, calendar cal: Calendar, midsleep: Int?) -> Night? {
        let today = midnight(now, cal)
        let usual = usual(sessions, now: now, calendar: cal)
        let wakeAt = Int(today.timeIntervalSince1970) + usual.wake * 60
        let offset = cal.timeZone.secondsFromGMT(for: Date(timeIntervalSince1970: Double(now)))
        let mine = sessions.filter { span($0) > 0 && $0.endTs <= now + 60 && midnight($0.endTs, cal) == today }
            .sorted { $0.effectiveStartTs < $1.effectiveStartTs }
        let blocks = (SleepStageTotals.mainNightGroupIndices(
            mine.map { SleepStageTotals.NightBlock(start: $0.effectiveStartTs, end: $0.endTs) }, offsetSec: offset, habitualMidsleepSec: midsleep) ?? [])
            .map { mine[$0] }
        if let start = blocks.map(\.effectiveStartTs).min(), let end = blocks.map(\.endTs).max(), end - start >= mainNight {
            let up = end - start >= fullNight || now >= wakeAt - early
            if !up || now - end > askWithin || !closed(end, strap, now) { return nil }
            return Night(start: start, end: end, asleepMin: asleep(blocks, start, end),
                         doubtful: doubtful(blocks, start, end, strap.heart, usual, cal), blocks: blocks, found: true)
        }
        return guessed(sessions, strap, now, wakeAt, usual)
    }

    /// Has the strap handed over everything up to the waking?
    private static func closed(_ end: Int, _ strap: Strap, _ now: Int) -> Bool {
        if strap.pendingSync { return false }
        let sync = strap.lastSyncAt ?? 0
        if sync >= end + nightClosed || (sync >= end && now - sync <= freshSync) { return true }
        return strap.heart.contains { $0 >= end + nightClosed && $0 <= end + 2 * nightClosed }
    }

    /// No night although it is well into the morning: the usual times, to be confirmed.
    private static func guessed(_ sessions: [CachedSleepSession], _ strap: Strap, _ now: Int, _ wakeAt: Int, _ usual: Usual) -> Night? {
        if now < wakeAt + earliestGuess || now > wakeAt + latestGuess { return nil }
        if strap.pendingSync || (strap.lastSyncAt ?? 0) < wakeAt { return nil }
        // Someone who just installed the app, or has not worn the strap for days, has no night to confirm.
        let wearing = strap.heart.contains { $0 < wakeAt } || sessions.contains { $0.endTs > wakeAt - 3 * 24 * hour && span($0) >= mainNight }
        if !wearing { return nil }
        let usualLength = wrap(usual.wake - usual.bed)
        let length = (180...840).contains(usualLength) ? usualLength : 480
        let start = wakeAt - length * 60
        return Night(start: start, end: wakeAt, asleepMin: Double(length), doubtful: true, blocks: overlapping(sessions, start, wakeAt), found: false)
    }

    /// Sleep already stored inside a window: a correction moves these instead of adding a second night.
    public static func overlapping(_ sessions: [CachedSleepSession], _ start: Int, _ end: Int) -> [CachedSleepSession] {
        sessions.filter { $0.endTs > start && $0.effectiveStartTs < end }
    }

    private static func asleep(_ blocks: [CachedSleepSession], _ start: Int, _ end: Int) -> Double {
        let stages = blocks.reduce(0) { $0 + (SleepStageTotals.minutes(fromStagesJSON: $1.stagesJSON)?.asleep ?? 0) }
        let whole = Double(end - start) / 60
        return stages >= 60 ? min(stages, whole) : whole
    }

    /// Too short or too long, less than half of its hours with any heart rate (the phone was far, so lying still
    /// and sleeping look alike), or much earlier than usual with nothing but stillness to say so. Times already
    /// corrected by hand are never questioned.
    private static func doubtful(_ blocks: [CachedSleepSession], _ start: Int, _ end: Int, _ heart: [Int], _ usual: Usual, _ cal: Calendar) -> Bool {
        if blocks.contains(where: \.userEdited) { return false }
        if end - start < 4 * hour || end - start > 11 * hour { return true }
        let hours = (end - start) / hour
        let covered = Set(heart.filter { $0 >= start && $0 < end }.map { ($0 - start) / hour })
        if covered.filter({ $0 < hours }).count * 2 < hours { return true }
        return (90...720).contains(wrap(usual.bed - minute(start, cal))) && !covered.contains(0) && !covered.contains(1)
    }

    /// The answer each question had the last time, and the day those are from; No where it was never asked.
    public struct Answers: Equatable, Sendable {
        public let yes: [Bool]
        public let from: String?
        public init(yes: [Bool], from: String?) { self.yes = yes; self.from = from }
    }

    public static func answers(_ entries: [JournalEntry], today: String) -> Answers {
        var last: [String: JournalEntry] = [:]
        for e in entries where e.day < today && questions.contains(e.question) {
            if let kept = last[e.question], kept.day >= e.day { continue }
            last[e.question] = e
        }
        return Answers(yes: questions.map { last[$0]?.answeredYes ?? false }, from: last.values.map(\.day).max())
    }

    // MARK: - What the answers show

    /// Days on each side before an effect is named, and how far back they count: WHOOP's own rule.
    public static let daysEachSide = 5
    public static let lookBackDays = 90

    /// The mean on Yes days, the mean on No days and their difference; nil until both sides have enough.
    public struct Habit: Equatable, Sendable {
        public let question: String
        public let yes: Int
        public let no: Int
        public let withIt: Double?
        public let withoutIt: Double?
        public init(question: String, yes: Int, no: Int, withIt: Double?, withoutIt: Double?) {
            self.question = question; self.yes = yes; self.no = no; self.withIt = withIt; self.withoutIt = withoutIt
        }
        public var delta: Double? { if let withIt, let withoutIt { return withIt - withoutIt } else { return nil } }
        public var missingYes: Int { max(0, MorningCheck.daysEachSide - yes) }
        public var missingNo: Int { max(0, MorningCheck.daysEachSide - no) }
    }

    /// Every question of the morning plus anything else answered in the journal, strongest effect first and then
    /// the ones closest to having one. Only days that have a value in `outcome` count, on both sides.
    public static func habits(_ entries: [JournalEntry], outcome: [String: Double], today: String) -> [Habit] {
        let from = DayKey.shift(today, 1 - lookBackDays)
        let recent = entries.filter { $0.day >= from && $0.day <= today && outcome[$0.day] != nil }
        let names = questions + Set(recent.map(\.question)).subtracting(questions).sorted()
        let all = names.map { q -> Habit in
            var seen = Set<String>()
            let rows = recent.filter { $0.question == q && seen.insert($0.day).inserted }
            let yes = rows.filter(\.answeredYes), no = rows.filter { !$0.answeredYes }
            let enough = yes.count >= daysEachSide && no.count >= daysEachSide
            func mean(_ r: [JournalEntry]) -> Double { TrendCompare.mean(r.compactMap { outcome[$0.day] }) }
            return Habit(question: q, yes: yes.count, no: no.count, withIt: enough ? mean(yes) : nil, withoutIt: enough ? mean(no) : nil)
        }
        func rank(_ h: Habit) -> (Double, Int) { (-(h.delta.map { abs($0) } ?? -1), h.missingYes + h.missingNo) }
        return all.enumerated().sorted { a, b in
            let (x, y) = (rank(a.element), rank(b.element))
            return x != y ? x < y : a.offset < b.offset
        }.map(\.element)
    }
}
