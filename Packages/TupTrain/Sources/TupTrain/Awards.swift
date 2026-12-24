import Foundation

/// The 76 awards: what each one asks and how far along the person is. Pure rules; gathering the days, keeping
/// what was earned and drawing are the callers'.
///
/// None of them asks for the hardest day possible or for less sleep. Whatever needs the whole day (Effort on
/// target, a light day) waits for the day to be over. Twin of the Android Awards.kt.
public enum Awards {

    public enum Family: CaseIterable, Sendable { case recovery, sleep, heart, steps, effort, training, habits, time, surprise }

    /// Easiest first.
    public enum Tier: Int, CaseIterable, Comparable, Sendable {
        case bronze, silver, gold, diamond
        public static func < (a: Tier, b: Tier) -> Bool { a.rawValue < b.rawValue }
    }

    /// What the figure of an award counts.
    public enum Counts: Sendable { case none, days, nights, mornings, inARow, minutes, steps, km, weeks, workouts, kg, groups }

    /// The names are the picture files and what is kept in the store: never rename one.
    public enum Award: String, CaseIterable, Sendable {
        case rec1, rec2, rec3, rec4, rec5, rec6, rec7, rec8
        case sono1, sono2, sono3, sono4, sono5, sono6, sono7, sono8
        case cor1, cor2, cor3, cor4, cor5, cor6, cor7, cor8
        case pas1, pas2, pas3, pas4, pas5, pas6, pas7, pas8
        case esf1, esf2, esf3, esf4, esf5, esf6, esf7, esf8
        case tre1, tre2, tre3, tre4, tre5, tre6, tre7, tre8
        case hab1, hab2, hab3, hab4, hab5, hab6, hab7, hab8
        case con1, con2, con3, con4, con5, con6, con7, con8, con9, con10, con11, con12
        case sur1, sur2, sur3, sur4, sur5, sur6, sur7, sur8

        private var facts: (family: Family, tier: Tier, target: Int, counts: Counts) {
            switch self {
            case .rec1: return (.recovery, .bronze, 1, .none)
            case .rec2: return (.recovery, .bronze, 10, .days)
            case .rec3: return (.recovery, .silver, 50, .days)
            case .rec4: return (.recovery, .diamond, 100, .days)
            case .rec5: return (.recovery, .bronze, 3, .inARow)
            case .rec6: return (.recovery, .gold, 7, .inARow)
            case .rec7: return (.recovery, .silver, 90, .none)
            case .rec8: return (.recovery, .silver, 1, .none)
            case .sono1: return (.sleep, .bronze, 1, .none)
            case .sono2: return (.sleep, .bronze, 1, .none)
            case .sono3: return (.sleep, .bronze, 10, .nights)
            case .sono4: return (.sleep, .silver, 50, .nights)
            case .sono5: return (.sleep, .diamond, 100, .nights)
            case .sono6: return (.sleep, .gold, 7, .inARow)
            case .sono7: return (.sleep, .silver, 7, .inARow)
            case .sono8: return (.sleep, .silver, 90, .minutes)
            case .cor1: return (.heart, .bronze, 1, .none)
            case .cor2: return (.heart, .bronze, 1, .none)
            case .cor3: return (.heart, .silver, 1, .none)
            case .cor4: return (.heart, .silver, 5, .inARow)
            case .cor5: return (.heart, .gold, 1, .none)
            case .cor6: return (.heart, .gold, 30, .nights)
            case .cor7: return (.heart, .silver, 10, .nights)
            case .cor8: return (.heart, .diamond, 14, .days)
            case .pas1: return (.steps, .bronze, 10_000, .steps)
            case .pas2: return (.steps, .silver, 15_000, .steps)
            case .pas3: return (.steps, .silver, 7, .inARow)
            case .pas4: return (.steps, .bronze, 42, .km)
            case .pas5: return (.steps, .silver, 430, .km)
            case .pas6: return (.steps, .gold, 1_000_000, .steps)
            case .pas7: return (.steps, .gold, 780, .km)
            case .pas8: return (.steps, .diamond, 4_180, .km)
            case .esf1: return (.effort, .bronze, 1, .none)
            case .esf2: return (.effort, .silver, 1, .none)
            case .esf3: return (.effort, .bronze, 1, .none)
            case .esf4: return (.effort, .gold, 20, .days)
            case .esf5: return (.effort, .bronze, 150, .minutes)
            case .esf6: return (.effort, .diamond, 4, .weeks)
            case .esf7: return (.effort, .gold, 1_000, .minutes)
            case .esf8: return (.effort, .silver, 1, .none)
            case .tre1: return (.training, .bronze, 1, .none)
            case .tre2: return (.training, .bronze, 10, .workouts)
            case .tre3: return (.training, .gold, 100, .workouts)
            case .tre4: return (.training, .silver, 6_000, .kg)
            case .tre5: return (.training, .diamond, 140_000, .kg)
            case .tre6: return (.training, .silver, 1, .none)
            case .tre7: return (.training, .gold, 10, .groups)
            case .tre8: return (.training, .silver, 4, .weeks)
            case .hab1: return (.habits, .bronze, 1, .none)
            case .hab2: return (.habits, .silver, 30, .mornings)
            case .hab3: return (.habits, .bronze, 7, .inARow)
            case .hab4: return (.habits, .gold, 30, .inARow)
            case .hab5: return (.habits, .silver, 14, .inARow)
            case .hab6: return (.habits, .silver, 7, .inARow)
            case .hab7: return (.habits, .bronze, 7, .inARow)
            case .hab8: return (.habits, .gold, 10, .days)
            case .con1: return (.time, .bronze, 7, .days)
            case .con2: return (.time, .bronze, 30, .days)
            case .con3: return (.time, .silver, 91, .days)
            case .con4: return (.time, .gold, 183, .days)
            case .con5: return (.time, .diamond, 365, .days)
            case .con6: return (.time, .diamond, 730, .days)
            case .con7: return (.time, .diamond, 1_095, .days)
            case .con8: return (.time, .diamond, 1_826, .days)
            case .con9: return (.time, .diamond, 3_652, .days)
            case .con10: return (.time, .bronze, 14, .nights)
            case .con11: return (.time, .silver, 60, .nights)
            case .con12: return (.time, .gold, 30, .nights)
            case .sur1: return (.surprise, .gold, 1, .none)
            case .sur2: return (.surprise, .silver, 1, .none)
            case .sur3: return (.surprise, .bronze, 1, .none)
            case .sur4: return (.surprise, .gold, 1, .none)
            case .sur5: return (.surprise, .silver, 1, .none)
            case .sur6: return (.surprise, .gold, 1, .none)
            case .sur7: return (.surprise, .silver, 1, .none)
            case .sur8: return (.surprise, .gold, 1, .none)
            }
        }

        public var key: String { rawValue }
        public var family: Family { facts.family }
        public var tier: Tier { facts.tier }
        public var target: Int { facts.target }
        public var counts: Counts { facts.counts }
    }

    /// One day. Recovery, sleep and Effort may come from an import; the rest only from this strap.
    /// `bedMin` counts from noon, so after midnight is later. `aim` is the Effort suggested for the day.
    public struct Day: Sendable {
        public var day: TrainDay
        public var worn = false
        public var ownNight = false
        public var recovery: Double?
        public var sleepMin: Double?
        public var needMin = 480.0
        public var deepMin: Double?
        public var bedMin: Int?
        public var resting: Double?
        public var restingUsual: Double?
        public var hrv: Double?
        public var hrvUsual: Double?
        public var signsNormal = false
        public var calmestEarly = false
        public var steps: Int?
        /// 0 to 21.
        public var effort: Double?
        public var aim: ClosedRange<Double>?
        public var strong: Int?
        /// Yes or no by the place of the question in the morning's list.
        public var answers: [Int: Bool] = [:]
        public var calm = false

        public init(_ day: TrainDay) { self.day = day }

        var green: Bool { recovery.map { whole($0) >= 67 } ?? false }
        var red: Bool { recovery.map { whole($0) < 34 } ?? false }
        var full: Bool { sleepMin.map { $0 > 0 && whole($0) >= whole(needMin) } ?? false }
    }

    /// `gym` is one done in the Training tab.
    public struct Workout: Sendable {
        public let day: TrainDay
        public let hour: Int
        public let gym: Bool
        public let kg: Double
        public let record: Bool
        public let groups: Set<MuscleGroup>
        public init(day: TrainDay, hour: Int, gym: Bool, kg: Double = 0, record: Bool = false, groups: Set<MuscleGroup> = []) {
            self.day = day; self.hour = hour; self.gym = gym; self.kg = kg; self.record = record; self.groups = groups
        }
    }

    public struct Facts: Sendable {
        public var today: TrainDay
        public var days: [Day]
        public var workouts: [Workout]
        public var heightCm: Double
        /// January firsts that began with the strap on.
        public var newYears: Set<TrainDay>
        /// Years the body is younger than the person, by the day it was worked out.
        public var yearsYounger: [TrainDay: Double]
        public var zone: TimeZone
        public init(today: TrainDay, days: [Day] = [], workouts: [Workout] = [], heightCm: Double = 170, newYears: Set<TrainDay> = [],
                    yearsYounger: [TrainDay: Double] = [:], zone: TimeZone = .current) {
            self.today = today; self.days = days; self.workouts = workouts; self.heightCm = heightCm
            self.newYears = newYears; self.yearsYounger = yearsYounger; self.zone = zone
        }
    }

    /// `value` is where the person is now, never above the target; `on` is the day it was reached.
    public struct Progress: Sendable {
        public let award: Award
        public let value: Int
        public let on: TrainDay?
    }

    static let walkStride = 0.415
    static let lightEffort = 10.0
    private static let monthNights = 10
    private static let sameBedtimeMin = 30
    private static let strongWeek = 150
    private static let (lateMeal, alcohol, coffee, screen) = (0, 1, 2, 3)

    static func whole(_ v: Double) -> Int { Int((v + 0.5).rounded(.down)) }

    public static func all(_ f: Facts) -> [Progress] {
        let r = Rules(f)
        return Award.allCases.map { a in
            let found = r.read(a)
            return Progress(award: a, value: found.on != nil ? a.target : min(max(found.value, 0), a.target), on: found.on)
        }
    }

    private struct Found {
        let value: Int
        let on: TrainDay?
    }

    private struct Rules {
        let f: Facts
        let days: [Day]
        let over: [Day]
        let byDay: [TrainDay: Day]
        let workouts: [Workout]
        let gym: [Workout]

        init(_ f: Facts) {
            self.f = f
            days = f.days.filter { $0.day <= f.today }.sorted { $0.day < $1.day }
            over = days.filter { $0.day < f.today }
            byDay = Dictionary(days.map { ($0.day, $0) }, uniquingKeysWith: { _, b in b })
            workouts = f.workouts.filter { $0.day <= f.today }.sorted { ($0.day, $0.hour) < ($1.day, $1.hour) }
            gym = workouts.filter(\.gym)
        }

        func read(_ a: Award) -> Found {
            switch a {
            case .rec1, .rec2, .rec3, .rec4: return count(a) { $0.green }
            case .rec5, .rec6: return row(a) { $0.green }
            case .rec7: return best(a) { $0.recovery.map(Awards.whole) }
            case .rec8: return count(a) { d in d.green && (1...2).contains { byDay[d.day - $0]?.red == true } }

            case .sono1: return count(a) { ($0.sleepMin ?? 0) > 0 }
            case .sono2, .sono3, .sono4, .sono5: return count(a) { $0.full }
            case .sono6: return row(a) { $0.full }
            case .sono7: return sameBedtime(a.target)
            case .sono8: return best(a) { $0.deepMin.map(Awards.whole) }

            case .cor1: return count(a) { $0.worn }
            case .cor2: return count(a) { d in less(d.resting, d.restingUsual) }
            case .cor3: return month({ $0.resting }) { before, now in before - now >= 2 }
            case .cor4: return row(a) { d in less(d.hrvUsual, d.hrv) }
            case .cor5: return month({ $0.hrv }) { before, now in now >= before * 1.05 }
            case .cor6: return ownLowest(after: a.target)
            case .cor7: return count(a) { $0.calmestEarly }
            case .cor8: return count(a) { $0.signsNormal }

            case .pas1, .pas2: return best(a) { $0.steps }
            case .pas3: return row(a) { ($0.steps ?? 0) >= 8_000 }
            case .pas4, .pas5, .pas7, .pas8:
                return sum(a, days.map { ($0.day, Double($0.steps ?? 0) * f.heightCm * Awards.walkStride / 100_000) })
            case .pas6: return sum(a, days.map { ($0.day, Double($0.steps ?? 0)) })

            case .esf1: return count(a) { ($0.effort ?? 0) >= 10 }
            case .esf2: return count(a) { ($0.effort ?? 0) >= 14 }
            case .esf3, .esf4: return dates(a, over.filter(onTarget).map(\.day))
            case .esf5: return strongWeek(a.target)
            case .esf6: return weeks(a, Dictionary(grouping: days) { TrainMath.weekStart($0.day) }.filter { $0.value.reduce(0) { $0 + ($1.strong ?? 0) } >= Awards.strongWeek }.map(\.key))
            case .esf7: return sum(a, days.map { ($0.day, Double($0.strong ?? 0)) })
            case .esf8: return dates(a, over.filter { $0.red && ($0.effort ?? 99) < Awards.lightEffort }.map(\.day))

            case .tre1, .tre2, .tre3: return dates(a, gym.map(\.day))
            case .tre4, .tre5: return sum(a, gym.map { ($0.day, $0.kg) })
            case .tre6: return dates(a, gym.filter(\.record).map(\.day))
            case .tre7: return wholeBody(a.target)
            case .tre8: return weeks(a, Dictionary(grouping: gym) { TrainMath.weekStart($0.day) }.filter { $0.value.count >= 2 }.map(\.key))

            case .hab1, .hab2: return count(a) { !$0.answers.isEmpty }
            case .hab3, .hab4: return row(a) { $0.answers[Awards.alcohol] == false }
            case .hab5: return row(a) { $0.answers[Awards.coffee] == false }
            case .hab6: return row(a) { $0.answers[Awards.screen] == false }
            case .hab7: return row(a) { $0.answers[Awards.lateMeal] == false }
            case .hab8: return count(a) { $0.calm }

            case .con1, .con2, .con3, .con4, .con5, .con6, .con7, .con8, .con9: return count(a) { $0.worn }
            case .con10, .con11: return count(a) { $0.ownNight }
            case .con12: return fullMonth()

            case .sur1: return dates(a, over.filter { $0.full && $0.green && onTarget($0) }.map(\.day))
            case .sur2: return dates(a, f.newYears.sorted())
            case .sur3: return dates(a, over.filter { d in
                d.day.weekday == 6 && d.full && (d.effort ?? 99) < Awards.lightEffort && !workouts.contains { $0.day == d.day }
            }.map(\.day))
            case .sur4: return dates(a, f.yearsYounger.filter { $0.value >= 1 }.map(\.key).sorted())
            case .sur5: return count(a) { $0.full && Awards.fullMoonNight($0.day, f.zone) }
            case .sur6: return count(a) { $0.green && $0.day.parts.day == 13 && $0.day.weekday == 4 }
            case .sur7: return dates(a, workouts.filter { (4...7).contains($0.hour) && byDay[$0.day]?.full == true }.map(\.day))
            case .sur8: return dates(a, over.filter { Awards.mirrored($0.steps ?? 0) }.map(\.day))
            }
        }

        private func less(_ a: Double?, _ b: Double?) -> Bool {
            guard let a, let b else { return false }
            return a < b
        }

        private func onTarget(_ d: Day) -> Bool {
            guard let effort = d.effort, let aim = d.aim else { return false }
            return aim.contains(Double(Awards.whole(effort * 10)) / 10)
        }

        private func dates(_ a: Award, _ on: [TrainDay]) -> Found { Found(value: on.count, on: on.count >= a.target ? on[a.target - 1] : nil) }

        private func count(_ a: Award, _ good: (Day) -> Bool) -> Found { dates(a, days.filter(good).map(\.day)) }

        private func best(_ a: Award, _ of: (Day) -> Int?) -> Found {
            Found(value: days.map { of($0) ?? 0 }.max() ?? 0, on: days.first { (of($0) ?? 0) >= a.target }?.day)
        }

        private func sum(_ a: Award, _ parts: [(TrainDay, Double)]) -> Found {
            var total = 0.0
            var on: TrainDay?
            for (d, v) in parts {
                total += v
                if on == nil && total >= Double(a.target) { on = d }
            }
            return Found(value: Int(min(total.rounded(.down), Double(a.target))), on: on)
        }

        /// Days in a row. A row still counts while today has not ended.
        private func row(_ a: Award, _ good: (Day) -> Bool) -> Found {
            run(days.filter(good).map(\.day), a.target, 1, aliveFrom: f.today - 1)
        }

        private func weeks(_ a: Award, _ good: [TrainDay]) -> Found { run(good.sorted(), a.target, 7, aliveFrom: TrainMath.weekStart(f.today) - 7) }

        private func run(_ good: [TrainDay], _ target: Int, _ step: Int, aliveFrom: TrainDay) -> Found {
            var length = 0
            var last: TrainDay?
            var on: TrainDay?
            for d in good {
                length = last == d - step ? length + 1 : 1
                if on == nil && length >= target { on = d }
                last = d
            }
            // A week is named by its Monday, but it was only complete once it had passed or today.
            let day = on.map { min($0 + (step - 1), f.today) }
            return Found(value: last.map { $0 >= aliveFrom } == true ? length : 0, on: day)
        }

        private func sameBedtime(_ target: Int) -> Found {
            var now = 0
            var on: TrainDay?
            for d in days where d.bedMin != nil {
                now = stride(from: target, through: 1, by: -1).first { n in
                    let beds = (0..<n).compactMap { byDay[d.day - $0]?.bedMin }.sorted()
                    return beds.count == n && beds.allSatisfy { abs($0 - beds[n / 2]) <= Awards.sameBedtimeMin }
                } ?? 0
                if on == nil && now >= target { on = d.day }
            }
            let last = days.last { $0.bedMin != nil }?.day
            return Found(value: last.map { $0 >= f.today - 1 } == true ? now : 0, on: on)
        }

        /// A whole month against the one before it.
        private func month(_ of: (Day) -> Double?, _ better: (Double, Double) -> Bool) -> Found {
            let means = Dictionary(grouping: days) { monthOf($0.day) }.mapValues { $0.compactMap(of) }
                .filter { $0.value.count >= Awards.monthNights }.mapValues { $0.reduce(0, +) / Double($0.count) }
            let won = means.keys.sorted().first { m in
                guard m < monthOf(f.today), let before = means[m - 1], let now = means[m] else { return false }
                return better(before, now)
            }
            return Found(value: 0, on: won.map { firstDay($0 + 1) - 1 })
        }

        /// Months counted from year zero, so they can be added.
        private func monthOf(_ d: TrainDay) -> Int { d.parts.year * 12 + d.parts.month - 1 }
        private func firstDay(_ month: Int) -> TrainDay { TrainDay(month / 12, month % 12 + 1, 1) }

        private func ownLowest(after: Int) -> Found {
            var low = Double.greatestFiniteMagnitude
            var nights = 0
            for d in days {
                guard let v = d.resting else { continue }
                if nights >= after && v < low { return Found(value: after, on: d.day) }
                low = min(low, v)
                nights += 1
            }
            return Found(value: nights, on: nil)
        }

        private func strongWeek(_ target: Int) -> Found {
            func ending(_ d: TrainDay) -> Int { (0...6).reduce(0) { $0 + (byDay[d - $1]?.strong ?? 0) } }
            return Found(value: ending(f.today), on: days.first { ending($0.day) >= target }?.day)
        }

        private func wholeBody(_ target: Int) -> Found {
            func ending(_ d: TrainDay) -> Int {
                let groups = gym.filter { $0.day <= d && $0.day > d - 7 }.reduce(into: Set<MuscleGroup>()) { $0.formUnion($1.groups) }
                return MuscleGroup.withGoal.filter(groups.contains).count
            }
            return Found(value: ending(f.today), on: gym.first { ending($0.day) >= target }?.day)
        }

        private func fullMonth() -> Found {
            let nights = Set(days.filter(\.ownNight).map(\.day))
            let won = Set(nights.map(monthOf)).sorted().first { m in (firstDay(m)..<firstDay(m + 1)).all(nights.contains) }
            // Tonight's night may still be on its way.
            let until = nights.contains(f.today) ? f.today : f.today - 1
            let month = monthOf(f.today)
            let soFar = monthOf(until) == month ? until.parts.day : 0
            let whole = (0..<soFar).allSatisfy { nights.contains(firstDay(month) + $0) }
            return Found(value: whole ? soFar : 0, on: won.map { firstDay($0 + 1) - 1 })
        }
    }

    /// The same number from either end, from a thousand on.
    static func mirrored(_ n: Int) -> Bool { n >= 1_000 && String(n) == String(String(n).reversed()) }

    // MARK: - The moon

    /// Whether the night that ended on `day` is the one closest to a full moon: noon to noon, local time.
    static func fullMoonNight(_ day: TrainDay, _ zone: TimeZone) -> Bool {
        var cal = Calendar(identifier: .gregorian)
        cal.timeZone = zone
        func noon(_ d: TrainDay) -> Double {
            let p = d.parts
            return cal.date(from: DateComponents(year: p.year, month: p.month, day: p.day, hour: 12))?.timeIntervalSince1970 ?? 0
        }
        let (from, to) = (noon(day - 1), noon(day))
        let near = (Double(day - TrainDay(2000, 1, 6)) / 29.530588861).rounded(.down)
        return [-1.0, 0, 1].contains { n in
            let m = fullMoon(near + n)
            return m >= from && m < to
        }
    }

    /// Full moon number `n` after the new moon of 6 January 2000, to within minutes (Meeus, chapter 49, main terms).
    private static func fullMoon(_ n: Double) -> Double {
        let k = n + 0.5
        func s(_ deg: Double) -> Double { sin(deg * .pi / 180) }
        let sun = 2.5534 + 29.10535670 * k
        let moon = 201.5643 + 385.81693528 * k
        let lat = 160.7108 + 390.67050284 * k
        var jd = 2_451_550.09766 + 29.530588861 * k
        jd += -0.40614 * s(moon) + 0.17302 * s(sun) + 0.01614 * s(2 * moon)
        jd += 0.01043 * s(2 * lat) + 0.00734 * s(moon - sun)
        jd += -0.00515 * s(moon + sun) + 0.00209 * s(2 * sun)
        return (jd - 2_440_587.5) * 86_400
    }
}

private extension Range where Bound == TrainDay {
    func all(_ good: (TrainDay) -> Bool) -> Bool { (0..<(upperBound - lowerBound)).allSatisfy { good(lowerBound + $0) } }
}
