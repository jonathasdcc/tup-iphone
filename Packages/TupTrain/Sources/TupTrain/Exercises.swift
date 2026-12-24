import Foundation

/// Where someone can train. The code is the letter the exercise file uses.
public enum Place: String, CaseIterable, Codable, Sendable {
    case gym = "GYM", dumbbells = "DUMBBELLS", bar = "BAR", floor = "FLOOR"

    public var code: Character {
        switch self {
        case .gym: return "A"
        case .dumbbells: return "H"
        case .bar: return "B"
        case .floor: return "N"
        }
    }

    public var label: String {
        switch self {
        case .gym: return "tuup_gym_place_gym"
        case .dumbbells: return "tuup_gym_place_dumbbells"
        case .bar: return "tuup_gym_place_bar"
        case .floor: return "tuup_gym_place_floor"
        }
    }
}

public enum ExerciseKind: String, CaseIterable, Sendable { case strength = "F", stretch = "A", cardio = "C" }

public struct Exercise: Equatable, Identifiable, Sendable {
    public let id: String
    public let namePt: String
    public let nameEn: String
    public let stepsPt: [String]
    public let stepsEn: [String]
    public let primary: [Muscle]
    public let secondary: [Muscle]
    public let equipment: String
    /// 1 easy, 2 medium, 3 hard.
    public let level: Int
    public let kind: ExerciseKind
    /// Joints it does not load: J knee, O shoulder, L lower back. Known only for the ones plans are built from.
    public let safeFor: String
    public let oneSide: Bool
    /// Counted in seconds instead of repetitions.
    public let timed: Bool
    /// Has a start and an end picture, shown as a two-frame animation.
    public let moves: Bool
    public let calisthenics: Bool
    /// Movement pattern and places, for the exercises plans are built from; nil for the others.
    public let pattern: String?
    public let places: String
    /// Position in the hand-picked list; -1 outside it.
    public let rank: Int
    /// Made by the person: no picture, no steps, and nothing known about the joints it loads.
    public let own: Bool

    public let groups: [MuscleGroup]
    public let alsoGroups: [MuscleGroup]
    public let regions: Set<String>
    public let alsoRegions: Set<String>

    init(
        id: String, namePt: String, nameEn: String, stepsPt: [String] = [], stepsEn: [String] = [], primary: [Muscle], secondary: [Muscle],
        equipment: String, level: Int, kind: ExerciseKind, safeFor: String = "", oneSide: Bool = false, timed: Bool, moves: Bool = false,
        calisthenics: Bool = false, pattern: String? = nil, places: String = "", rank: Int = -1, own: Bool = false
    ) {
        self.id = id
        self.namePt = namePt
        self.nameEn = nameEn
        self.stepsPt = stepsPt
        self.stepsEn = stepsEn
        self.primary = primary
        self.secondary = secondary
        self.equipment = equipment
        self.level = level
        self.kind = kind
        self.safeFor = safeFor
        self.oneSide = oneSide
        self.timed = timed
        self.moves = moves
        self.calisthenics = calisthenics
        self.pattern = pattern
        self.places = places
        self.rank = rank
        self.own = own
        let groups = primary.map(\.group).distinct()
        self.groups = groups
        alsoGroups = secondary.map(\.group).distinct().filter { !groups.contains($0) }
        let regions = Set(primary.map(\.region))
        self.regions = regions
        alsoRegions = Set(secondary.map(\.region)).subtracting(regions)
    }

    public var name: String { Exercises.portuguese ? namePt : nameEn }
    public var steps: [String] { Exercises.portuguese ? stepsPt : stepsEn }

    /// No weight to pick up: the weight box starts at zero and means "extra weight".
    public var bodyweight: Bool { Self.withoutWeight.contains(equipment) || kind != .strength }

    public func doable(at place: Place) -> Bool {
        if own { return true }
        switch place {
        case .gym: return true
        case .dumbbells: return ["none", "dumbbell", "flat_bench"].contains(equipment)
        case .bar: return ["none", "pull_up_bar", "rings", "dip_station"].contains(equipment)
        case .floor: return equipment == "none"
        }
    }

    /// The picture's file name, without its extension.
    public func picture(end: Bool) -> String { "\(id)_\(end && moves ? "b" : "a")" }

    private static let withoutWeight: Set<String> = [
        "none", "pull_up_bar", "rings", "dip_station", "suspension_trainer", "stability_ball", "bosu_ball",
        "ab_wheel", "loop_band", "resistance_band", "plyo_box", "climbing_rope", "glute_ham_developer",
        "back_extension_machine", "assisted_pullup_machine",
    ]
}

/// An exercise the person made. A deleted one is kept as `gone`, so past workouts still show its name and muscles.
public struct OwnExercise: Equatable, Sendable {
    public var id: String
    public var name: String
    public var main: Muscle
    public var helps: [Muscle]
    public var weighted: Bool
    public var timed: Bool
    public var gone: Bool

    public static let weight = "own_weight"

    public init(id: String, name: String, main: Muscle, helps: [Muscle] = [], weighted: Bool = true, timed: Bool = false, gone: Bool = false) {
        self.id = id
        self.name = name
        self.main = main
        self.helps = helps
        self.weighted = weighted
        self.timed = timed
        self.gone = gone
    }

    public var exercise: Exercise {
        Exercise(
            id: id, namePt: name, nameEn: name, primary: [main], secondary: helps.filter { $0 != main },
            equipment: weighted ? Self.weight : "none", level: 2, kind: .strength, timed: timed, own: true
        )
    }

    var json: [String: Any] {
        ["id": id, "name": name, "main": main.rawValue, "helps": helps.map(\.rawValue), "weight": weighted, "timed": timed, "gone": gone]
    }

    init?(json o: [String: Any]) {
        guard let id = o["id"] as? String, !id.isEmpty, let main = Muscle(rawValue: o["main"] as? String ?? "") else { return nil }
        self.init(
            id: id, name: o["name"] as? String ?? "", main: main,
            helps: (o["helps"] as? [String] ?? []).compactMap(Muscle.init(rawValue:)),
            weighted: o["weight"] as? Bool ?? true, timed: o["timed"] as? Bool ?? false, gone: o["gone"] as? Bool ?? false
        )
    }
}

/// The list of exercises, in the order of the file.
public struct Catalog: Sendable {
    public let all: [Exercise]
    /// The hand-picked ones, in the order plans choose from.
    public let picked: [Exercise]
    /// Also holds the deleted ones, for past workouts; they are never offered.
    private let byId: [String: Exercise]

    public init(_ all: [Exercise], hidden: [Exercise] = []) {
        self.all = all
        picked = all.filter { $0.rank >= 0 && $0.pattern != nil }.sorted { $0.rank < $1.rank }
        byId = Dictionary((hidden + all).map { ($0.id, $0) }, uniquingKeysWith: { $1 })
    }

    public subscript(id: String) -> Exercise? { byId[id] }

    /// The list with the person's own exercises in place of any it already had.
    public func with(_ own: [OwnExercise]) -> Catalog {
        Catalog(all.filter { !$0.own } + own.filter { !$0.gone }.map(\.exercise), hidden: own.filter(\.gone).map(\.exercise))
    }
}

/// The exercise list, read once from the app's own files. Data and pictures: RepDB (repdb.co), names and steps
/// in Portuguese are ours. Nothing is downloaded.
public enum Exercises {
    private static let lock = NSLock()
    nonisolated(unsafe) private static var loaded: Catalog?
    nonisolated(unsafe) private static var mine: [OwnExercise] = []

    public static let portuguese: Bool = (Bundle.main.preferredLocalizations.first ?? "en").hasPrefix("pt")

    /// Nil until `load` ran. Reading the file takes a moment, so screens ask off the main thread.
    public static var catalog: Catalog? { lock.withLock { loaded } }

    /// The person's own exercises, kept by the store.
    public static var own: [OwnExercise] {
        get { lock.withLock { mine } }
        set { lock.withLock { if mine != newValue { mine = newValue; loaded = loaded?.with(newValue) } } }
    }

    @discardableResult
    public static func load(_ file: URL) throws -> Catalog {
        if let catalog { return catalog }
        let list = try parse(Data(contentsOf: file))
        return lock.withLock {
            let made = Catalog(list).with(mine)
            loaded = made
            return made
        }
    }

    public static func name(_ id: String) -> String {
        if let e = catalog?[id] { return e.name }
        let words = id.replacingOccurrences(of: "-", with: " ")
        return words.prefix(1).uppercased() + words.dropFirst()
    }

    private struct Entry: Decodable {
        let k, n, e: String
        let s, t, a, b: [String]?
        let q, c, d, p, w: String?
        let l, u, f, i, y, r: Int?
    }

    static func parse(_ data: Data) throws -> [Exercise] {
        try JSONDecoder().decode([Entry].self, from: data).map { o in
            Exercise(
                id: o.k, namePt: o.n, nameEn: o.e, stepsPt: o.s ?? [], stepsEn: o.t ?? [],
                primary: (o.a ?? []).compactMap(Muscle.init(rawValue:)), secondary: (o.b ?? []).compactMap(Muscle.init(rawValue:)),
                equipment: o.q ?? "none", level: o.l ?? 2, kind: ExerciseKind(rawValue: o.c ?? "") ?? .strength, safeFor: o.d ?? "",
                oneSide: o.u == 1, timed: o.f == 1, moves: o.i == 2, calisthenics: o.y == 1, pattern: o.p, places: o.w ?? "", rank: o.r ?? -1
            )
        }
    }
}
