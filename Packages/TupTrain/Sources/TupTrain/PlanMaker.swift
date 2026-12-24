import Foundation

/// One exercise inside a workout. For timed exercises `low` and `high` are seconds.
public struct PlanItem: Equatable, Hashable, Sendable {
    public var exercise: String
    public var sets: Int
    public var low: Int
    public var high: Int
    public var rest: Int

    public init(exercise: String, sets: Int, low: Int, high: Int, rest: Int) {
        self.exercise = exercise
        self.sets = sets
        self.low = low
        self.high = high
        self.rest = rest
    }
}

public struct Plan: Equatable, Identifiable, Sendable {
    public var id: String
    public var name: String
    public var items: [PlanItem]
    public var updatedAt: Int

    public init(id: String, name: String, items: [PlanItem], updatedAt: Int = 0) {
        self.id = id
        self.name = name
        self.items = items
        self.updatedAt = updatedAt
    }
}

public enum Goal: String, CaseIterable, Sendable {
    case muscle, strength, lean, calisthenics

    public var label: String {
        switch self {
        case .muscle: return "tuup_gym_goal_muscle"
        case .strength: return "tuup_gym_goal_strength"
        case .lean: return "tuup_gym_goal_lean"
        case .calisthenics: return "tuup_gym_goal_calis"
        }
    }
}

public enum Focus: String, CaseIterable, Sendable {
    case chest, back, shoulders, arms, legs, glutes, abs

    public var label: String {
        switch self {
        case .chest: return "tuup_gym_g_chest"
        case .back: return "tuup_gym_g_back"
        case .shoulders: return "tuup_gym_g_shoulders"
        case .arms: return "tuup_gym_focus_arms"
        case .legs: return "tuup_gym_focus_legs"
        case .glutes: return "tuup_gym_g_glutes"
        case .abs: return "tuup_gym_g_abs"
        }
    }
}

public enum Pain: String, CaseIterable, Sendable {
    case knee = "KNEE", shoulder = "SHOULDER", lowerBack = "LOWER_BACK"

    public var code: Character {
        switch self {
        case .knee: return "J"
        case .shoulder: return "O"
        case .lowerBack: return "L"
        }
    }

    public var label: String {
        switch self {
        case .knee: return "tuup_gym_pain_knee"
        case .shoulder: return "tuup_gym_pain_shoulder"
        case .lowerBack: return "tuup_gym_pain_back"
        }
    }
}

/// The answers to the questions. Levels go from 1 to 3.
public struct Answers: Equatable, Sendable {
    public var goal: Goal?
    public var place: Place?
    public var level: Int?
    public var pushUps: Int?
    public var pullUps: Int?
    /// The days chosen for training, Monday = 0.
    public var weekdays: [Int]?
    public var minutes: Int?
    public var focus: [Focus]?
    public var pain: [Pain]?

    public init(
        goal: Goal? = nil, place: Place? = nil, level: Int? = nil, pushUps: Int? = nil, pullUps: Int? = nil,
        weekdays: [Int]? = nil, minutes: Int? = nil, focus: [Focus]? = nil, pain: [Pain]? = nil
    ) {
        self.goal = goal
        self.place = place
        self.level = level
        self.pushUps = pushUps
        self.pullUps = pullUps
        self.weekdays = weekdays
        self.minutes = minutes
        self.focus = focus
        self.pain = pain
    }
}

public enum Question: String, CaseIterable, Sendable {
    case goal, place, pushUps, pullUps, level, days, minutes, focus, pain

    public var title: String {
        switch self {
        case .goal: return "tuup_gym_q_goal"
        case .place: return "tuup_gym_q_place"
        case .pushUps: return "tuup_gym_q_push"
        case .pullUps: return "tuup_gym_q_pull"
        case .level: return "tuup_gym_q_level"
        case .days: return "tuup_gym_q_days"
        case .minutes: return "tuup_gym_q_minutes"
        case .focus: return "tuup_gym_q_focus"
        case .pain: return "tuup_gym_q_pain"
        }
    }

    public var hint: String? {
        switch self {
        case .days: return "tuup_gym_q_days_hint"
        case .focus: return "tuup_gym_q_focus_hint"
        case .pain: return "tuup_gym_q_pain_hint"
        default: return nil
        }
    }
}

public struct MadeItem: Equatable, Sendable {
    public let slot: String
    public let item: PlanItem
    /// How many exercises fit this slot, so the swap button knows when to hide.
    public let options: Int
}

/// A day of a made plan.
public struct MadeDay: Equatable, Sendable {
    public let title: String
    public let suffix: String
    public let weekday: Int
    public let items: [MadeItem]
    public let minutes: Int
}

public struct MadePlan: Equatable, Sendable {
    public let days: [MadeDay]
    public let removedForPain: Int
    /// The whole body on two days in a row, which leaves no time to recover.
    public let needsGap: Bool
}

/// Turns the answers into a week of training. Plain rules, no AI: a split for the number of days, each day a list
/// of movement patterns, each pattern filled with the hardest exercise the person can do where they train.
public enum PlanMaker {
    static let setupSeconds = 300
    static let changeSeconds = 60
    /// How many training days a week the splits cover.
    public static let days = 2...6

    public static func questions(_ a: Answers) -> [Question] {
        var out: [Question] = [.goal, .place]
        if a.place == .bar || a.place == .floor {
            out.append(.pushUps)
            if a.place == .bar { out.append(.pullUps) }
        } else {
            out.append(.level)
        }
        return out + [.days, .minutes, .focus, .pain]
    }

    /// The places offered: someone who chose calisthenics is only asked whether there is a bar.
    public static func places(_ goal: Goal?) -> [Place] { goal == .calisthenics ? [.bar, .floor] : Place.allCases }

    public static func complete(_ a: Answers) -> Bool {
        guard a.goal != nil, let place = a.place, days.contains(a.weekdays?.count ?? 0), a.minutes != nil else { return false }
        switch place {
        case .bar: return a.pushUps != nil && a.pullUps != nil
        case .floor: return a.pushUps != nil
        default: return a.level != nil
        }
    }

    private struct Shape {
        let title: String
        let letter: String
        let patterns: [String]
        init(_ title: String, _ letter: String, _ patterns: String) {
            self.title = title
            self.letter = letter
            self.patterns = patterns.split(separator: " ").map(String.init)
        }
    }

    private static let shapes: [Character: Shape] = [
        "A": Shape("tuup_gym_day_full", "A", "QUADRI PEITO COSTASH POSTI OMBROL CORE BICEPS TRICEPS PANT"),
        "B": Shape("tuup_gym_day_full", "B", "POST COSTASV OMBROV PERNAU PEITOI CORE PANT BICEPS TRICEPS"),
        "C": Shape("tuup_gym_day_full", "C", "QUADRI COSTASH PEITOI GLUTEO OMBROP TRICEPS BICEPS CORE PANT"),
        "S": Shape("tuup_gym_day_upper", "A", "PEITO COSTASH OMBROV COSTASV TRICEPS BICEPS OMBROL PEITOS"),
        "T": Shape("tuup_gym_day_upper", "B", "COSTASV PEITOI COSTASH OMBROL BICEPS TRICEPS OMBROP PEITOS"),
        "I": Shape("tuup_gym_day_legs", "A", "QUADRI POST PERNAU POSTI PANT CORE JOELHO"),
        "J": Shape("tuup_gym_day_legs", "B", "GLUTEO QUADRI POSTI PANT JOELHO CORE PERNAU"),
        "E": Shape("tuup_gym_day_push", "", "PEITO OMBROV PEITOI OMBROL TRICEPS PEITOS TRICEPS"),
        "X": Shape("tuup_gym_day_pull", "", "COSTASV COSTASH BICEPS OMBROP COSTASH BICEPS CORE"),
        "P": Shape("tuup_gym_day_legs", "", "QUADRI POST PERNAU POSTI PANT CORE JOELHO"),
    ]
    private static let splits = [2: "AB", 3: "ABC", 4: "SITJ", 5: "SIEXP", 6: "EXPEXP"]

    /// What to try when nothing fits a pattern where the person trains.
    private static let instead = [
        "OMBROV": "PEITOI", "COSTASV": "COSTASH", "COSTASH": "COSTASV", "GLUTEO": "POSTI", "POSTI": "GLUTEO",
        "POST": "GLUTEO", "JOELHO": "PERNAU", "PERNAU": "GLUTEO", "PEITOS": "PEITOI", "PEITOI": "PEITO",
        "OMBROL": "OMBROV", "OMBROP": "COSTASH", "TRICEPS": "PEITO", "QUADRI": "PERNAU",
    ]
    private static let pulls: Set<String> = ["COSTASH", "COSTASV", "BICEPS"]
    private static let mains: Set<String> = ["PEITO", "PEITOI", "OMBROV", "COSTASH", "COSTASV", "QUADRI", "POST", "GLUTEO"]
    private static let pushDay: Set<String> = ["PEITO", "PEITOI", "PEITOS", "OMBROV", "OMBROL", "TRICEPS"]
    private static let pullDay: Set<String> = ["COSTASH", "COSTASV", "BICEPS", "OMBROP"]
    private static let extraUpper: [Focus: [String]] = [
        .chest: ["PEITOS"], .back: ["COSTASH"], .shoulders: ["OMBROL"], .arms: ["BICEPS", "TRICEPS"], .abs: ["CORE"],
    ]
    private static let extraLower: [Focus: [String]] = [.legs: ["QUADRI", "PERNAU"], .glutes: ["GLUTEO"], .abs: ["CORE"]]

    /// Nil until every question has an answer. `swaps` is how many times the person asked for another exercise in a slot.
    public static func make(_ picked: [Exercise], _ a: Answers, swaps: [String: Int] = [:]) -> MadePlan? {
        guard complete(a), let place = a.place, let goal = a.goal, let weekdays = a.weekdays?.sorted(), let budget = a.minutes else { return nil }
        let dayCount = weekdays.count
        let pain = a.pain ?? []
        let focus = a.focus ?? []
        let noGym = place == .bar || place == .floor
        var used: [String: Int] = [:]

        func level(for pattern: String) -> Int {
            if !noGym { return a.level ?? 1 }
            if place == .bar && pulls.contains(pattern) { return a.pullUps ?? 1 }
            return a.pushUps ?? 1
        }
        func hurts(_ e: Exercise) -> Bool { pain.contains { !e.safeFor.contains($0.code) } }
        func atHomeFirst(_ e: Exercise) -> Int { place == .dumbbells && e.places.contains(Place.floor.code) ? 1 : 0 }
        func candidates(_ pattern: String) -> [Exercise] {
            picked
                .filter { $0.pattern == pattern && $0.places.contains(place.code) && $0.level <= level(for: pattern) && !hurts($0) }
                .stable { (atHomeFirst($0), -$0.level) < (atHomeFirst($1), -$1.level) }
        }

        // With few exercises to choose from, repeating the whole body is worth more than splitting it.
        let wholeBody = place == .floor || (noGym && pain.contains(.shoulder))
        let split = Array(wholeBody ? String("ABCABC".prefix(dayCount)) : splits[dayCount] ?? "AB")
        var made: [MadeDay] = []
        for (dayIndex, code) in split.enumerated() {
            guard let shape = shapes[code] else { continue }
            let extras = extrasFor(code, focus)
            var patterns = shape.patterns
            for p in extras {
                let at = patterns.firstIndex(of: p)
                if let at, at > 2 { patterns.remove(at: at) }
                if at == nil || at! > 2 { patterns.insert(p, at: 2) }
            }
            var items: [MadeItem] = []
            var seconds = setupSeconds
            for (j, wanted) in patterns.enumerated() {
                let today = Set(items.map(\.item.exercise))
                var pattern = wanted
                var list = candidates(pattern)
                var tries = 0
                while tries < 4, list.allSatisfy({ today.contains($0.id) }) {
                    tries += 1
                    guard let other = instead[pattern] else { break }
                    pattern = other
                    list = candidates(pattern)
                }
                list = list.filter { !today.contains($0.id) }.stable { (used[$0.id] ?? 0) < (used[$1.id] ?? 0) }
                if list.isEmpty { continue }
                let slot = "\(dayIndex)-\(j)"
                let e = list[(swaps[slot] ?? 0) % list.count]
                let item = dose(e, goal, budget, level(for: pattern), main: mains.contains(pattern), position: items.count, extra: extras.contains(wanted))
                let cost = Self.seconds(item, timed: e.timed)
                if items.count >= 3 && seconds + cost > budget * 60 + 90 { continue }
                if budget == 75 && items.count >= 8 { continue }
                seconds += cost
                used[e.id, default: 0] += 1
                items.append(MadeItem(slot: slot, item: item, options: list.count))
            }
            // Two rounds of the same three days, or two of the same whole-body day, need telling apart.
            let half = dayIndex < 3
            let letter = shape.letter.isEmpty ? (dayCount == 6 ? (half ? "A" : "B") : "") : shape.letter
            let round = split.filter { $0 == code }.count > 1 && !shape.letter.isEmpty ? (half ? "1" : "2") : ""
            made.append(MadeDay(title: shape.title, suffix: letter + round, weekday: weekdays[dayIndex], items: items, minutes: toFive(seconds)))
        }
        return MadePlan(
            days: made,
            removedForPain: pain.isEmpty ? 0 : picked.filter { $0.places.contains(place.code) && hurts($0) }.count,
            needsGap: split.allSatisfy { "ABC".contains($0) } && weekdays.contains { weekdays.contains(($0 + 1) % 7) }
        )
    }

    private static func toFive(_ seconds: Int) -> Int { Int((Double(seconds) / 300).rounded(.toNearestOrAwayFromZero)) * 5 }

    private static func extrasFor(_ code: Character, _ focus: [Focus]) -> [String] {
        focus.flatMap { f -> [String] in
            let all = (extraUpper[f] ?? []) + (extraLower[f] ?? [])
            guard "SIJTPEX".contains(code) else { return all }
            return all.filter { p in
                if p == "CORE" { return "IJPX".contains(code) }
                if "IJP".contains(code) { return !pushDay.contains(p) && !pullDay.contains(p) }
                if code == "E" { return pushDay.contains(p) }
                if code == "X" { return pullDay.contains(p) }
                return pushDay.contains(p) || pullDay.contains(p)
            }
        }.distinct()
    }

    private static func dose(_ e: Exercise, _ goal: Goal, _ budget: Int, _ level: Int, main: Bool, position: Int, extra: Bool) -> PlanItem {
        var low = 8
        var high = 12
        var rest = 90
        var sets = 3
        switch goal {
        case .muscle:
            if !main { (low, high, rest) = (10, 15, 60) }
        case .strength:
            if main && position < 3 { (low, high, rest) = level == 1 ? (6, 8, 150) : (4, 6, 180) }
        case .lean:
            (low, high, rest) = (10, 15, 60)
        case .calisthenics:
            if e.level > 1 { (low, high, rest) = (5, 8, 120) } else { (low, high) = (8, 15) }
        }
        if goal != .calisthenics && e.places.contains(Place.floor.code) && !e.places.contains(Place.gym.code) {
            (low, high) = e.level > 1 ? (6, 12) : (10, 20)
        }
        if e.timed { (low, high) = (20, 40) }
        if level == 3 && main && position < 2 { sets = 4 }
        if extra && level > 1 { sets = 4 }
        if budget == 30 {
            sets = 3
            rest = min(rest, goal == .strength ? 120 : 90)
        }
        return PlanItem(exercise: e.id, sets: sets, low: low, high: high, rest: rest)
    }

    static func seconds(_ item: PlanItem, timed: Bool) -> Int { item.sets * ((timed ? 30 : 40) + item.rest) + changeSeconds }

    /// How long a workout takes, to the nearest five minutes.
    public static func minutes(_ items: [PlanItem], timed: (String) -> Bool) -> Int {
        items.isEmpty ? 0 : toFive(setupSeconds + items.reduce(0) { $0 + seconds($1, timed: timed($1.exercise)) })
    }

    /// Sensible starting numbers for an exercise added by hand.
    public static func defaults(_ e: Exercise, rest: Int) -> PlanItem {
        switch e.kind {
        case .cardio: return PlanItem(exercise: e.id, sets: 1, low: 600, high: 600, rest: rest)
        case .stretch: return PlanItem(exercise: e.id, sets: 2, low: 20, high: 30, rest: 15)
        case .strength: return PlanItem(exercise: e.id, sets: 3, low: e.timed ? 20 : 8, high: e.timed ? 40 : 12, rest: rest)
        }
    }
}

extension Array {
    /// Sorted, with equal ones kept in the order they were in.
    public func stable(_ before: (Element, Element) -> Bool) -> [Element] {
        enumerated().sorted { a, b in
            if before(a.element, b.element) { return true }
            if before(b.element, a.element) { return false }
            return a.offset < b.offset
        }.map(\.element)
    }
}
