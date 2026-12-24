import Foundation

/// One set that was done. Times are epoch milliseconds.
public struct LiveSet: Codable, Equatable, Sendable {
    public var item: Int
    public var weight: Double
    /// Repetitions, or seconds for a timed exercise.
    public var reps: Int
    public var start: Int
    public var end: Int
    /// What the strap counted; nil when it did not count this one.
    public var counted: Int?
    /// The number came from the plan, not from the strap or the person.
    public var assumed: Bool
}

/// An exercise in the running workout. `weight` and `reps` are what the next set starts from.
public struct LiveItem: Codable, Equatable, Sendable {
    public var exercise: String
    public var sets: Int
    public var low: Int
    public var high: Int
    public var rest: Int
    public var timed: Bool
    public var weight: Double
    public var reps: Int

    public init(exercise: String, sets: Int, low: Int, high: Int, rest: Int, timed: Bool, weight: Double, reps: Int) {
        self.exercise = exercise
        self.sets = sets
        self.low = low
        self.high = high
        self.rest = rest
        self.timed = timed
        self.weight = weight
        self.reps = reps
    }
}

public enum Phase: String, Codable, Sendable { case set, rest, complete }

/// A running workout. Every change returns a new value, so the screen, the notification and the saved copy always
/// agree, and undo is just the previous one.
///
/// One double tap means one thing only: the set is done. During rest it means the next set is done too, because
/// people often start before the rest is over and nobody should have to look at a screen for that.
public struct Session: Codable, Equatable, Sendable {
    public let id: String
    public let planId: String?
    public let name: String
    public let startedAt: Int
    public var items: [LiveItem]
    public var done: [LiveSet] = []
    public var current = 0
    public var phase = Phase.set
    public var phaseStart: Int
    public var restEnd = 0
    public var restTotal = 0

    static let tapGap = 5_000

    public init(id: String, planId: String?, name: String, startedAt: Int, items: [LiveItem]) {
        self.id = id
        self.planId = planId
        self.name = name
        self.startedAt = startedAt
        self.items = items
        phaseStart = startedAt
    }

    public var item: LiveItem? { items.indices.contains(current) ? items[current] : nil }
    public func doneIn(_ index: Int) -> Int { done.reduce(0) { $0 + ($1.item == index ? 1 : 0) } }
    public var setsDone: Int { done.count }
    public var setsPlanned: Int { items.indices.reduce(0) { $0 + max(items[$1].sets, doneIn($1)) } }
    public func left(_ index: Int) -> Int { max(0, items[index].sets - doneIn(index)) }
    public var lastActivity: Int { max(startedAt, done.last?.end ?? 0, phase == .set ? phaseStart : 0) }
    public func restLeft(_ now: Int) -> Int { max(0, restEnd - now) }

    /// A strap can report one double tap twice, and nobody does two sets five seconds apart.
    public func acceptsTap(_ now: Int) -> Bool {
        phase != .complete && !items.isEmpty && now - (done.last?.end ?? 0) >= Self.tapGap
    }

    private func with(_ change: (inout Session) -> Void) -> Session {
        var s = self
        change(&s)
        return s
    }

    public func setDone(_ now: Int) -> Session {
        guard let it = item, phase != .complete else { return self }
        let start = phase == .rest ? min(restEnd, now) : phaseStart
        let reps = it.timed ? min(max((now - start) / 1000, 1), 3600) : it.reps
        return with { s in
            s.done.append(LiveSet(item: current, weight: it.weight, reps: reps, start: start, end: now, counted: nil, assumed: !it.timed))
            s.phaseStart = now
            if let to = s.nextIndex {
                s.current = to
                s.phase = .rest
                s.restEnd = now + it.rest * 1000
                s.restTotal = it.rest
            } else {
                s.finishSets(now)
            }
        }
    }

    private mutating func finishSets(_ now: Int) {
        phase = .complete
        phaseStart = now
        restEnd = 0
        restTotal = 0
    }

    /// Same exercise while it has sets left, then the first one that still does.
    private var nextIndex: Int? {
        if items.indices.contains(current) && left(current) > 0 { return current }
        let after = items.indices.filter { $0 > current }
        let before = items.indices.filter { $0 < current }
        return (after + before).first { left($0) > 0 }
    }

    /// The rest ran out, or was skipped at `now`.
    public func startSet(_ now: Int) -> Session {
        guard phase == .rest else { return self }
        return with { $0.phase = .set; $0.phaseStart = now; $0.restEnd = 0; $0.restTotal = 0 }
    }

    public func addRest(_ seconds: Int, _ now: Int) -> Session {
        guard phase == .rest else { return self }
        let end = restEnd + seconds * 1000
        return end <= now ? startSet(now) : with { $0.restEnd = end; $0.restTotal = max(1, restTotal + seconds) }
    }

    public func setWeight(_ weight: Double) -> Session { editItem(current) { $0.weight = min(max(weight, 0), 999) } }
    public func setReps(_ reps: Int) -> Session { editItem(current) { $0.reps = min(max(reps, 0), 999) } }

    /// Corrects the set that was just done. The next one starts from the corrected number too.
    public func correctLast(reps: Int? = nil, weight: Double? = nil) -> Session { correct(done.count - 1, reps: reps, weight: weight) }

    public func correct(_ index: Int, reps: Int? = nil, weight: Double? = nil) -> Session {
        guard done.indices.contains(index) else { return self }
        var set = done[index]
        set.reps = min(max(reps ?? set.reps, 0), 3600)
        set.weight = min(max(weight ?? set.weight, 0), 999)
        set.assumed = set.assumed && reps == nil
        let changed = with { $0.done[index] = set }
        return weight == nil ? changed : changed.editItem(set.item) { $0.weight = set.weight }
    }

    /// The strap's own count for a set that was filled in from the plan.
    public func counted(_ index: Int, _ reps: Int) -> Session {
        guard done.indices.contains(index) else { return self }
        return with { $0.done[index].reps = reps; $0.done[index].counted = reps; $0.done[index].assumed = false }
    }

    /// Takes back the last set and goes back to doing it.
    public func undo(_ now: Int) -> Session {
        guard let last = done.last else { return self }
        return with { s in
            s.done.removeLast()
            s.current = last.item
            s.phase = .set
            s.phaseStart = min(last.start, now)
            s.restEnd = 0
            s.restTotal = 0
        }
    }

    public func goTo(_ index: Int, _ now: Int) -> Session {
        guard items.indices.contains(index) else { return self }
        return with { s in
            if left(index) == 0 { s.items[index].sets = doneIn(index) + 1 }
            s.current = index
            if phase == .complete {
                s.phase = .set
                s.phaseStart = now
            }
        }
    }

    public func changeSets(_ index: Int, by: Int, _ now: Int) -> Session {
        guard items.indices.contains(index) else { return self }
        var s = editItem(index) { $0.sets = min(max(items[index].sets + by, max(1, doneIn(index))), 20) }
        if s.phase == .complete {
            if s.left(index) > 0 {
                s.current = index
                s.phase = .set
                s.phaseStart = now
            }
        } else if s.left(s.current) == 0 {
            if let to = s.nextIndex { s.current = to } else { s.finishSets(now) }
        }
        return s
    }

    public func add(_ item: LiveItem, _ now: Int) -> Session {
        with { s in
            s.items.append(item)
            if phase == .complete || items.isEmpty {
                s.current = s.items.count - 1
                s.phase = .set
                s.phaseStart = now
            }
        }
    }

    /// Swaps an exercise nobody has done a set of yet.
    public func replace(_ index: Int, _ item: LiveItem) -> Session { doneIn(index) > 0 ? self : editItem(index) { $0 = item } }

    private func editItem(_ index: Int, _ change: (inout LiveItem) -> Void) -> Session {
        guard items.indices.contains(index) else { return self }
        return with { change(&$0.items[index]) }
    }

    public var volume: Double { done.reduce(0) { $0 + (items[$1.item].timed ? 0 : $1.weight * Double($1.reps)) } }

    /// Average rest really taken between sets, seconds.
    public var averageRest: Int {
        let rests = zip(done, done.dropFirst()).map { ($1.start - $0.end) / 1000 }.filter { (1...1800).contains($0) }
        return rests.isEmpty ? 0 : rests.reduce(0, +) / rests.count
    }

    public var saved: Data? { try? JSONEncoder().encode(self) }

    public init?(saved: Data?) {
        guard let saved, let s = try? JSONDecoder().decode(Session.self, from: saved) else { return nil }
        self = s
    }

    /// The workout as it is stored, ended at `end` (milliseconds).
    public func finished(at end: Int) -> DoneWorkout {
        var seen: [String: Int] = [:]
        return DoneWorkout(
            id: id, planId: planId, name: name, start: startedAt / 1000, end: max(end, startedAt + 1000) / 1000,
            sets: done.enumerated().map { i, d in
                let e = items[d.item].exercise
                seen[e, default: 0] += 1
                let rest = i + 1 < done.count ? max(0, (done[i + 1].start - d.end) / 1000) : nil
                return DoneSet(exercise: e, index: seen[e] ?? 1, weight: d.weight, reps: d.reps, start: d.start / 1000, end: d.end / 1000, rest: rest)
            }
        )
    }
}
