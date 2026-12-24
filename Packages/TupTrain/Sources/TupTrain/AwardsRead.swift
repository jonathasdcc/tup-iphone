import Foundation

/// How much of an earned award the person has seen.
public enum AwardSeen: Int, Comparable, Sendable {
    case new, shown, visited
    public static func < (a: AwardSeen, b: AwardSeen) -> Bool { a.rawValue < b.rawValue }
}

public struct AwardItem: Equatable, Identifiable, Sendable {
    public let award: Awards.Award
    public let value: Int
    public let on: TrainDay?
    public var seen: AwardSeen
    public init(_ award: Awards.Award, _ value: Int, on: TrainDay? = nil, seen: AwardSeen = .visited) {
        self.award = award; self.value = value; self.on = on; self.seen = seen
    }
    public var id: String { award.key }
    public var earned: Bool { on != nil }
    public var left: Int { max(0, award.target - value) }
    public var fraction: Double { earned ? 1 : Double(value) / Double(award.target) }
    public var secret: Bool { !earned && award.family == .surprise }
}

public struct AwardsRead: Sendable {
    /// Training awards exist only while its tab is on.
    public let items: [AwardItem]
    public init(_ all: [AwardItem], training: Bool) { items = training ? all : all.filter { $0.award.family != .training } }

    public var earned: Int { items.filter(\.earned).count }
    public var fresh: [AwardItem] { items.filter { $0.earned && $0.seen == .new } }
    public var unvisited: Bool { items.contains { $0.earned && $0.seen != .visited } }

    /// The ones under way with the least missing.
    public var closest: [AwardItem] {
        let under = items.filter { !$0.earned && !$0.secret && $0.value > 0 && $0.left > 0 && $0.award.target > 1 }
        return Array(under.stable { $0.fraction > $1.fraction }.prefix(3))
    }

    /// What comes after `a` in its own collection.
    public func after(_ a: Awards.Award) -> AwardItem? {
        let all = Awards.Award.allCases
        let rest = items.filter { $0.award.family == a.family && !$0.earned && !$0.secret && $0.award.target > 1 && $0.award.counts == a.counts }
        guard let at = all.firstIndex(of: a) else { return rest.first }
        return rest.first { i in all.firstIndex(of: i.award).map { $0 > at } ?? false } ?? rest.first
    }

    /// The finest first, for the page that greets several at once.
    public static func finest(_ items: [AwardItem]) -> [AwardItem] {
        items.stable { a, b in
            if a.award.tier != b.award.tier { return a.award.tier > b.award.tier }
            return (a.on?.number ?? 0) > (b.on?.number ?? 0)
        }
    }

    /// Keeps the earned day already written; anything newly reached comes in as new.
    public static func withKept(_ now: [Awards.Progress], _ kept: [Awards.Award: (on: TrainDay, seen: AwardSeen)]) -> [AwardItem] {
        now.map { p in
            if let old = kept[p.award] { return AwardItem(p.award, p.award.target, on: old.on, seen: old.seen) }
            if let on = p.on { return AwardItem(p.award, p.award.target, on: on, seen: .new) }
            return AwardItem(p.award, p.value)
        }
    }

    /// Finished workouts, oldest first, each judged against the ones before it.
    public static func gym(_ all: [DoneWorkout], _ catalog: Catalog?) -> [Awards.Workout] {
        let done = all.filter { !$0.sets.isEmpty }.sorted { $0.start < $1.start }
        var beaten = false
        return done.enumerated().map { i, w in
            let record = !beaten && !TrainMath.records(before: Array(done[..<i]), now: w.sets, catalog).isEmpty
            beaten = beaten || record
            let credit = catalog.map { TrainMath.credit(TrainMath.pairs([w], $0)) } ?? [:]
            let hour = Calendar.current.component(.hour, from: Date(timeIntervalSince1970: TimeInterval(w.start)))
            return Awards.Workout(day: w.day, hour: hour, gym: true, kg: TrainMath.volume(w, catalog), record: record,
                                  groups: Set(credit.filter { $0.value.total > 0 }.map(\.key)))
        }
    }
}
