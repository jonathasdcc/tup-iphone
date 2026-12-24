import Foundation

/// One finished set, as stored. Times are epoch seconds.
public struct DoneSet: Equatable, Sendable {
    public var exercise: String
    public var index: Int
    public var weight: Double
    public var reps: Int
    public var start: Int
    public var end: Int
    public var rest: Int?

    public init(exercise: String, index: Int, weight: Double, reps: Int, start: Int, end: Int, rest: Int?) {
        self.exercise = exercise
        self.index = index
        self.weight = weight
        self.reps = reps
        self.start = start
        self.end = end
        self.rest = rest
    }
}

public struct DoneWorkout: Equatable, Identifiable, Sendable {
    public var id: String
    public var planId: String?
    public var name: String
    public var start: Int
    public var end: Int
    public var sets: [DoneSet]

    public init(id: String, planId: String?, name: String, start: Int, end: Int, sets: [DoneSet]) {
        self.id = id
        self.planId = planId
        self.name = name
        self.start = start
        self.end = end
        self.sets = sets
    }

    public var day: TrainDay { TrainDay(ts: start) }

    public func sport(_ catalog: Catalog) -> String {
        let all = sets.compactMap { catalog[$0.exercise] }
        return !all.isEmpty && all.allSatisfy(\.calisthenics) ? "Calisthenics" : "Strength"
    }
}

/// What is marked for a day.
public enum DayMark: Equatable, Sendable {
    case rest
    /// Training, without saying which workout.
    case train
    case workout(String)

    init?(_ text: String?) {
        switch text {
        case "rest": self = .rest
        case "train": self = .train
        case let t? where t.hasPrefix("p:"): self = .workout(String(t.dropFirst(2)))
        default: return nil
        }
    }

    var text: String {
        switch self {
        case .rest: return "rest"
        case .train: return "train"
        case .workout(let id): return "p:" + id
        }
    }
}

public struct TrainSettings: Equatable, Sendable {
    /// Monday first. Nil = nothing marked.
    public var week: [DayMark?] = Array(repeating: nil, count: 7)
    /// Days marked one by one; they win over `week`.
    public var dates: [TrainDay: DayMark] = [:]
    public var doubleTap = true
    public var rest = 90
    public var buzzStrap = true
    public var buzzPhone = true
    public var weightStep = 2.5
    public var countReps = true
    /// Calisthenics: how far along each ladder, by ladder key.
    public var ladders: [String: Int] = [:]
    /// What the exercise scores go by. The questions fill these in, and the catalogue changes them.
    public var place = Place.gym
    public var level = 2
    public var pain: Set<Pain> = []
    public var favorites: [String] = []
    public var own: [OwnExercise] = []

    public init() {}

    public func mark(_ day: TrainDay) -> DayMark? { dates[day] ?? week[day.weekday] }
    public var anyMark: Bool { week.contains { $0 != nil } }

    /// The same text the Android app stores, so a backup means the same in both.
    public var json: String {
        let o: [String: Any] = [
            "week": week.map { $0?.text ?? "" },
            "dates": Dictionary(uniqueKeysWithValues: dates.map { ($0.key.key, $0.value.text) }),
            "tap": doubleTap, "rest": rest, "strap": buzzStrap, "phone": buzzPhone, "step": weightStep, "reps": countReps,
            "ladders": ladders, "place": place.rawValue, "level": level, "pain": pain.map(\.rawValue).sorted(),
            "liked": favorites, "own": own.map(\.json),
        ]
        guard let data = try? JSONSerialization.data(withJSONObject: o, options: [.sortedKeys]) else { return "{}" }
        return String(decoding: data, as: UTF8.self)
    }

    public init(json text: String?) {
        guard let text, let o = (try? JSONSerialization.jsonObject(with: Data(text.utf8))) as? [String: Any] else { return }
        let stored = o["week"] as? [String] ?? []
        week = (0..<7).map { stored.indices.contains($0) ? DayMark(stored[$0]) : nil }
        for (key, value) in o["dates"] as? [String: String] ?? [:] {
            if let day = TrainDay(key), let mark = DayMark(value) { dates[day] = mark }
        }
        doubleTap = o["tap"] as? Bool ?? doubleTap
        rest = o["rest"] as? Int ?? rest
        buzzStrap = o["strap"] as? Bool ?? buzzStrap
        buzzPhone = o["phone"] as? Bool ?? buzzPhone
        weightStep = o["step"] as? Double ?? (o["step"] as? Int).map(Double.init) ?? weightStep
        countReps = o["reps"] as? Bool ?? countReps
        ladders = o["ladders"] as? [String: Int] ?? ladders
        place = Place(rawValue: o["place"] as? String ?? "") ?? place
        level = min(max(o["level"] as? Int ?? level, 1), 3)
        pain = Set((o["pain"] as? [String] ?? []).compactMap(Pain.init(rawValue:)))
        favorites = o["liked"] as? [String] ?? favorites
        own = (o["own"] as? [[String: Any]] ?? []).compactMap(OwnExercise.init(json:))
    }
}

/// Everything the Training tab shows, in one value. Workouts are newest first.
public struct TrainData: Equatable, Sendable {
    public var plans: [Plan] = []
    public var workouts: [DoneWorkout] = []
    public var settings = TrainSettings()
    public var ready = false

    public init(plans: [Plan] = [], workouts: [DoneWorkout] = [], settings: TrainSettings = TrainSettings(), ready: Bool = false) {
        self.plans = plans
        self.workouts = workouts
        self.settings = settings
        self.ready = ready
    }

    public func plan(_ id: String?) -> Plan? { plans.first { $0.id == id } }

    /// The mark for a day, ignoring a workout that was deleted since.
    public func mark(_ day: TrainDay) -> DayMark? {
        let m = settings.mark(day)
        if case .workout(let id)? = m, plan(id) == nil { return .train }
        return m
    }

    /// What to offer for a day: the marked workout, else the one done longest ago.
    public func plan(for day: TrainDay) -> Plan? {
        if case .workout(let id)? = mark(day) { return plan(id) }
        return nextPlan
    }

    /// Next in turn: never done first, then the one whose last time is the oldest.
    public var nextPlan: Plan? {
        func last(_ p: Plan) -> Int { workouts.first { $0.planId == p.id }?.start ?? Int.min }
        return plans.map { ($0, last($0)) }.stable { $0.1 < $1.1 }.first?.0
    }

    public func workouts(on day: TrainDay) -> [DoneWorkout] { workouts.filter { $0.day == day } }
}

/// An exercise and how many sets of it.
public struct ExerciseSets: Equatable, Sendable {
    public let exercise: Exercise
    public let sets: Int
    public init(_ exercise: Exercise, _ sets: Int) {
        self.exercise = exercise
        self.sets = sets
    }
}

/// One set's worth of credit per muscle group: 1 for the main ones, a half for the ones that help.
public struct MuscleSets: Equatable, Sendable {
    public var main = 0.0
    public var helped = 0.0
    public var total: Double { main + helped }
}

public struct LastTime: Equatable, Sendable {
    public let workout: DoneWorkout
    /// Never empty.
    public let sets: [DoneSet]
    public var best: DoneSet { sets.max { ($0.weight, $0.reps) < ($1.weight, $1.reps) } ?? sets[0] }
}

public struct NewRecord: Equatable, Sendable {
    public enum Kind: Sendable { case weight, reps }
    public let exercise: String
    public let kind: Kind
    public let value: Double
}

/// The next set's starting point, and why.
public struct Suggestion: Equatable, Sendable {
    public let weight: Double
    public let reps: Int
    public let wentUp: Bool
    public let last: LastTime?
}

public enum TrainMath {
    public static let weekGoal = 10.0

    public static func weekStart(_ day: TrainDay) -> TrainDay { day - day.weekday }

    public static func inWeek(_ all: [DoneWorkout], _ day: TrainDay) -> [DoneWorkout] {
        let from = weekStart(day)
        return all.filter { (from..<(from + 7)).contains($0.day) }
    }

    public static func credit(_ pairs: [ExerciseSets]) -> [MuscleGroup: MuscleSets] {
        var out: [MuscleGroup: MuscleSets] = [:]
        for p in pairs where p.exercise.kind == .strength {
            p.exercise.groups.forEach { out[$0, default: MuscleSets()].main += Double(p.sets) }
            p.exercise.alsoGroups.forEach { out[$0, default: MuscleSets()].helped += Double(p.sets) / 2 }
        }
        return out
    }

    /// The same credit by drawn body part, for the heat map.
    public static func regions(_ pairs: [ExerciseSets]) -> [String: Double] {
        var out: [String: Double] = [:]
        for p in pairs where p.exercise.kind == .strength {
            p.exercise.regions.forEach { out[$0, default: 0] += Double(p.sets) }
            p.exercise.alsoRegions.forEach { out[$0, default: 0] += Double(p.sets) / 2 }
        }
        return out
    }

    public static func pairs(_ workouts: [DoneWorkout], _ catalog: Catalog) -> [ExerciseSets] {
        var order: [String] = []
        var count: [String: Int] = [:]
        for s in workouts.flatMap(\.sets) {
            if count[s.exercise] == nil { order.append(s.exercise) }
            count[s.exercise, default: 0] += 1
        }
        return order.compactMap { id in catalog[id].map { ExerciseSets($0, count[id] ?? 0) } }
    }

    public static func pairs(_ items: [PlanItem], _ catalog: Catalog) -> [ExerciseSets] {
        items.compactMap { i in catalog[i.exercise].map { ExerciseSets($0, i.sets) } }
    }

    public static func history(_ all: [DoneWorkout], _ exercise: String) -> [LastTime] {
        all.compactMap { w in
            let sets = w.sets.filter { $0.exercise == exercise }
            return sets.isEmpty ? nil : LastTime(workout: w, sets: sets)
        }
    }

    /// Weight goes up one step once every planned set reached the top of the range at the same weight.
    /// Otherwise the same weight again, with the repetitions of last time.
    public static func suggest(_ all: [DoneWorkout], _ e: Exercise, _ item: PlanItem, step: Double) -> Suggestion {
        guard let last = history(all, e.id).first else { return Suggestion(weight: 0, reps: e.timed ? item.high : item.low, wentUp: false, last: nil) }
        let weight = last.best.weight
        let same = last.sets.filter { $0.weight == weight }
        let earned = !e.timed && weight > 0 && last.sets.count >= item.sets && same.count == last.sets.count && same.allSatisfy { $0.reps >= item.high }
        if earned { return Suggestion(weight: weight + step, reps: item.low, wentUp: true, last: last) }
        return Suggestion(weight: weight, reps: max(1, same.first?.reps ?? 1), wentUp: false, last: last)
    }

    /// Heaviest weight, or most repetitions where there is no weight. The first time an exercise is done is not a record.
    public static func records(before: [DoneWorkout], now: [DoneSet], _ catalog: Catalog?) -> [NewRecord] {
        now.map(\.exercise).distinct().compactMap { id in
            let sets = now.filter { $0.exercise == id }
            let old = before.flatMap(\.sets).filter { $0.exercise == id }
            guard !old.isEmpty, catalog?[id]?.kind != .cardio else { return nil }
            let (weight, oldWeight) = (sets.map(\.weight).max() ?? 0, old.map(\.weight).max() ?? 0)
            let (reps, oldReps) = (sets.map(\.reps).max() ?? 0, old.map(\.reps).max() ?? 0)
            if weight > oldWeight { return NewRecord(exercise: id, kind: .weight, value: weight) }
            if weight == 0 && oldWeight == 0 && reps > oldReps { return NewRecord(exercise: id, kind: .reps, value: Double(reps)) }
            return nil
        }
    }

    public static func volume(_ w: DoneWorkout, _ catalog: Catalog?) -> Double {
        w.sets.reduce(0) { $0 + (catalog?[$1.exercise]?.timed == true ? 0 : $1.weight * Double($1.reps)) }
    }
}

/// Calisthenics ladders, easy to hard.
public enum Ladder: String, CaseIterable, Sendable {
    case push, pull, legs, abs, handstand = "hand"

    public var key: String { rawValue }
    public var label: String { "tuup_gym_l_" + rawValue }

    public var steps: [String] {
        switch self {
        case .push: return ["wall-push-ups", "incline-push-ups", "knee-push-ups", "push-up", "diamond-push-ups", "archer-push-ups", "pseudo-planche-push-ups", "planche"]
        case .pull: return ["dead-hang", "scapular-pull-ups", "negative-pull-ups", "chin-ups", "pull-up", "archer-pull-ups", "muscle-ups"]
        case .legs: return ["bodyweight-squat", "bodyweight-reverse-lunge", "bulgarian-split-squat", "single-leg-box-squat", "pistol-squat"]
        case .abs: return ["plank", "dead-bug", "hollow-body-hold", "hanging-knee-raise", "l-sit", "dragon-flag"]
        case .handstand: return ["pike-push-ups", "handstand-hold", "handstand-push-ups"]
        }
    }

    /// Three sets of this, and the next step is open.
    public static func goal(_ e: Exercise) -> Int {
        if e.id == "negative-pull-ups" { return 5 }
        return e.timed ? 30 : e.level > 1 ? 8 : 12
    }

    /// Reached when one workout had three sets at the goal.
    public static func reached(_ e: Exercise, _ workouts: [DoneWorkout]) -> Bool {
        workouts.contains { w in w.sets.filter { $0.exercise == e.id && $0.reps >= goal(e) }.count >= 3 }
    }
}
