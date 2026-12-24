import Foundation

/// What the person wants to train: a whole muscle group, or one part of it.
public struct Aim: Hashable, Sendable {
    public enum Part: String, CaseIterable, Sendable {
        case frontDelt = "FRONT_DELT", sideDelt = "SIDE_DELT", rearDelt = "REAR_DELT"
        case lats = "LATS", midBack = "MID_BACK"
        case frontAbs = "FRONT_ABS", sideAbs = "SIDE_ABS"
        case gluteMax = "GLUTE_MAX", gluteSide = "GLUTE_SIDE"

        private var facts: (group: MuscleGroup, label: String, muscles: Set<Muscle>) {
            switch self {
            case .frontDelt: return (.shoulders, "tuup_gym_c_front", [.frontDelt])
            case .sideDelt: return (.shoulders, "tuup_gym_c_side", [.sideDelt, .supraspinatus])
            case .rearDelt: return (.shoulders, "tuup_gym_c_rear", [.rearDelt])
            case .lats: return (.back, "tuup_gym_c_lats", [.lats])
            case .midBack: return (.back, "tuup_gym_c_mid_back", [.rhomboids, .cuff])
            case .frontAbs: return (.abs, "tuup_gym_c_front", [.rectus, .transverse])
            case .sideAbs: return (.abs, "tuup_gym_c_sides", [.obliques])
            case .gluteMax: return (.glutes, "tuup_gym_c_glute_main", [.gluteMax])
            case .gluteSide: return (.glutes, "tuup_gym_c_glute_side", [.gluteMed, .abductors])
            }
        }
        public var group: MuscleGroup { facts.group }
        public var label: String { facts.label }
        public var muscles: Set<Muscle> { facts.muscles }
    }

    public let group: MuscleGroup
    public let part: Part?

    public init(_ group: MuscleGroup, _ part: Part? = nil) {
        self.group = group
        self.part = part
    }

    public var muscles: Set<Muscle> { part?.muscles ?? Set(Muscle.allCases.filter { $0.group == group }) }
    public var parts: [Part] { Part.allCases.filter { $0.group == group } }

    /// Plain text, for a page's address.
    public var text: String { group.rawValue + (part.map { "." + $0.rawValue } ?? "") }

    public init?(text: String?) {
        let bits = (text ?? "").split(separator: ".", maxSplits: 1).map(String.init)
        guard let first = bits.first, let group = MuscleGroup(rawValue: first) else { return nil }
        let part = bits.count > 1 ? Part(rawValue: bits[1]) : nil
        self.init(group, part?.group == group ? part : nil)
    }
}

/// Why an exercise got its score. Each rule says what it is worth at most; together they make ten.
public enum Rule: CaseIterable, Sendable {
    case muscle, progress, week, level, basic

    public var most: Double {
        switch self {
        case .muscle: return 5
        case .progress: return 2
        default: return 1
        }
    }

    public var label: String {
        switch self {
        case .muscle: return "tuup_gym_c_r_muscle"
        case .progress: return "tuup_gym_c_r_progress"
        case .week: return "tuup_gym_c_r_week"
        case .level: return "tuup_gym_c_r_level"
        case .basic: return "tuup_gym_c_r_basic"
        }
    }
}

/// What is known about an exercise and the joint that hurts.
public enum Comfort: Int, Comparable, Sendable {
    case fine, unknown, bothers
    public static func < (a: Comfort, b: Comfort) -> Bool { a.rawValue < b.rawValue }
}

public struct Score: Equatable, Sendable {
    public let points: [Rule: Double]
    /// The muscles of the aim this one is for; empty when it only helps them.
    public let main: [Muscle]
    /// Those of `main` with few sets this week.
    public let missing: [Muscle]
    public let comfort: Comfort
    public var total: Double { points.values.reduce(0, +) }
}

public struct Ranked: Identifiable, Sendable {
    public let exercise: Exercise
    public let score: Score
    public var id: String { exercise.id }
}

/// Scores an exercise from 0 to 10 for one aim, with fixed rules and no AI. It is a help to choose, not a measure:
/// the weights are ours. The muscle is worth half of it, because an exercise for another muscle is the wrong one
/// however good it is.
public enum Scoring {
    /// Below this many sets in the week a muscle still needs work: half of the goal.
    public static let fewSets = TrainMath.weekGoal / 2

    /// Sets by muscle, finer than `TrainMath.credit`: the front of the shoulder does not make up for its side.
    public static func setsByMuscle(_ pairs: [ExerciseSets]) -> [Muscle: Double] {
        var out: [Muscle: Double] = [:]
        for p in pairs where p.exercise.kind == .strength {
            let main = Set(p.exercise.primary)
            main.forEach { out[$0, default: 0] += Double(p.sets) }
            Set(p.exercise.secondary).subtracting(main).forEach { out[$0, default: 0] += Double(p.sets) / 2 }
        }
        return out
    }

    /// Nil when the exercise does not touch the aim, or is not for strength.
    public static func score(_ e: Exercise, _ aim: Aim, level: Int, week: [Muscle: Double], pain: Set<Pain> = []) -> Score? {
        guard e.kind == .strength else { return nil }
        let muscles = aim.muscles
        let main = e.primary.filter(muscles.contains)
        if main.isEmpty && !e.secondary.contains(where: muscles.contains) { return nil }
        // A muscle named twice in the data, as the side of the shoulder is, has one count on screen.
        func sets(_ m: Muscle) -> Double { week.filter { $0.key.label == m.label }.values.max() ?? 0 }
        var seen = Set<String>()
        let missing = main.filter { sets($0) < fewSets && seen.insert($0.label).inserted }
        return Score(
            points: [
                .muscle: main.isEmpty ? 2 : muscles.contains(e.primary[0]) ? 5 : 4,
                .progress: e.timed ? 0.5 : e.bodyweight ? 1 : 2,
                .week: missing.isEmpty ? 0 : 1,
                // Nobody knows how hard the person's own exercise is better than the person.
                .level: e.own || e.level == level ? 1 : e.level < level ? 0.5 : 0,
                .basic: e.rank >= 0 ? 1 : 0,
            ],
            main: main, missing: missing, comfort: comfort(e, pain)
        )
    }

    public static func comfort(_ e: Exercise, _ pain: Set<Pain>) -> Comfort {
        if pain.isEmpty { return .fine }
        // The joints were only looked at for the hand-picked ones.
        if e.rank < 0 { return .unknown }
        return pain.contains { !e.safeFor.contains($0.code) } ? .bothers : .fine
    }

    /// The exercises for the aim that fit the place and the level, best first; what may hurt goes to the end.
    public static func rank(_ all: [Exercise], _ aim: Aim, place: Place, level: Int, week: [Muscle: Double], pain: Set<Pain> = []) -> [Ranked] {
        all.filter { $0.doable(at: place) && ($0.own || $0.level <= level) }
            .compactMap { e in score(e, aim, level: level, week: week, pain: pain).map { Ranked(exercise: e, score: $0) } }
            .sorted { a, b in
                if a.score.comfort != b.score.comfort { return a.score.comfort < b.score.comfort }
                let (x, y) = (a.score.total, b.score.total)
                if x != y { return x > y }
                let (i, j) = (a.exercise.rank >= 0 ? a.exercise.rank : Int.max, b.exercise.rank >= 0 ? b.exercise.rank : Int.max)
                return i != j ? i < j : a.exercise.name < b.exercise.name
            }
    }
}
