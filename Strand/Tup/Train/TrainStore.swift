import Foundation
import TupTrain
import WhoopStore

/// Plans, finished workouts and choices of the Training tab, in the strength tables of the database, so they are
/// part of every backup. The choices live in one archived plan row, because those tables have no place for them.
@MainActor final class TrainStore: ObservableObject {
    /// Not a strap: training belongs to the person, and stays when the strap changes.
    private static let device = "tup-train"
    private static let settingsId = "tup.train.settings"

    @Published private(set) var data = TrainData()
    /// Every exercise, the person's own ones included.
    @Published private(set) var catalog: Catalog?
    var database: () async -> WhoopStore? = { nil }
    /// One change at a time, in the order they were asked for.
    private var writing: Task<Void, Never>?

    static func newId() -> String { UUID().uuidString.lowercased() }
    private var now: Int { Int(Date().timeIntervalSince1970) }

    private func write(_ work: @escaping (WhoopStore) async throws -> Void) {
        let before = writing
        writing = Task {
            await before?.value
            guard let db = await database() else { return }
            try? await work(db)
        }
    }

    func load() async {
        guard let db = await database(), !data.ready else { return }
        let device = Self.device
        let programs = (try? await db.liftPrograms(deviceId: device, includeArchived: true)) ?? []
        var plans: [Plan] = []
        for p in programs.sorted(by: { $0.createdAt < $1.createdAt }) where !p.archived && p.id != Self.settingsId {
            let items = (try? await db.liftProgramItems(programId: p.id)) ?? []
            plans.append(Plan(id: p.id, name: p.name, items: items.map {
                PlanItem(exercise: $0.exercise, sets: $0.targetSets ?? 3, low: $0.targetRepsLow ?? 8, high: $0.targetRepsHigh ?? 12, rest: $0.restSec ?? 90)
            }, updatedAt: p.updatedAt))
        }
        var workouts: [DoneWorkout] = []
        for s in (try? await db.liftSessions(deviceId: device, fromTs: 0, toTs: Int(Int32.max))) ?? [] {
            guard let end = s.endTs else { continue }
            let sets = (try? await db.liftSets(sessionId: s.id)) ?? []
            workouts.append(DoneWorkout(id: s.id, planId: s.programId, name: s.programName ?? "", start: s.startTs, end: end, sets: sets.map {
                DoneSet(exercise: $0.exercise, index: $0.setIndex, weight: $0.weightKg ?? 0, reps: $0.reps ?? 0, start: $0.startTs ?? 0, end: $0.endTs ?? 0, rest: $0.restSec)
            }))
        }
        let settings = TrainSettings(json: programs.first { $0.id == Self.settingsId }?.note)
        Exercises.own = settings.own
        data = TrainData(plans: plans, workouts: workouts, settings: settings, ready: true)
    }

    /// Once the exercise file is read, or when the person changed one of their own.
    func gatherExercises() {
        Exercises.own = data.settings.own
        catalog = Exercises.catalog?.with(data.settings.own)
    }

    func changeSettings(_ change: (inout TrainSettings) -> Void) {
        guard data.ready else { return }
        let own = data.settings.own
        change(&data.settings)
        if data.settings.own != own { gatherExercises() }
        let row = LiftProgramRow(id: Self.settingsId, deviceId: Self.device, name: "", note: data.settings.json, createdAt: now, updatedAt: now, archived: true)
        write { _ = try await $0.upsertLiftPrograms([row]) }
    }

    func savePlans(_ plans: [Plan]) {
        let stamp = now
        let device = Self.device
        for (i, plan) in plans.enumerated() {
            var p = plan
            p.updatedAt = stamp + i
            if let at = data.plans.firstIndex(where: { $0.id == p.id }) { data.plans[at] = p } else { data.plans.append(p) }
            // The row keeps its first `createdAt`, so an edited plan keeps its place in the list.
            let row = LiftProgramRow(id: p.id, deviceId: device, name: p.name, note: nil, createdAt: p.updatedAt, updatedAt: p.updatedAt, archived: false)
            let items = p.items.enumerated().map { n, it in
                LiftProgramItemRow(id: "\(p.id):\(n)", deviceId: device, programId: p.id, ord: n, exercise: it.exercise, targetSets: it.sets,
                                   targetRepsLow: it.low, targetRepsHigh: it.high, targetRpe: nil, targetWeightKg: nil, restSec: it.rest, note: nil)
            }
            write {
                _ = try await $0.upsertLiftPrograms([row])
                _ = try await $0.replaceLiftProgramItems(programId: row.id, items: items)
            }
        }
    }

    /// Archived, not erased: finished workouts still point at it.
    func deletePlan(_ id: String) {
        guard let p = data.plans.first(where: { $0.id == id }) else { return }
        data.plans.removeAll { $0.id == id }
        let row = LiftProgramRow(id: id, deviceId: Self.device, name: p.name, note: nil, createdAt: now, updatedAt: now, archived: true)
        write { _ = try await $0.upsertLiftPrograms([row]) }
    }

    func saveWorkout(_ w: DoneWorkout, _ catalog: Catalog?) {
        data.workouts = (data.workouts.filter { $0.id != w.id } + [w]).sorted { $0.start > $1.start }
        let device = Self.device
        let row = LiftSessionRow(id: w.id, deviceId: device, startTs: w.start, endTs: w.end, sport: catalog.map(w.sport) ?? "Strength",
                                 programId: w.planId, programName: w.name, sessionRpe: nil, note: nil)
        let sets = w.sets.enumerated().map { i, s in
            let e = catalog?[s.exercise]
            return LiftSetRow(id: "\(w.id):\(i)", deviceId: device, sessionId: w.id, ord: i, exercise: s.exercise,
                              primaryMuscle: e?.primary.compactMap(\.stored).first, secondaryMuscles: e?.secondary.compactMap(\.stored) ?? [],
                              setIndex: s.index, weightKg: s.weight, reps: s.reps, rpe: nil, isWarmup: false,
                              startTs: s.start, endTs: s.end, restSec: s.rest, note: nil)
        }
        write {
            _ = try await $0.upsertLiftSessions([row])
            _ = try await $0.upsertLiftSets(sets)
        }
    }

    /// New times for the workout that began at `start`, so its Effort is still found by its start.
    func moveWorkout(_ start: Int, to newStart: Int, _ newEnd: Int) {
        guard let at = data.workouts.firstIndex(where: { $0.start == start }) else { return }
        data.workouts[at].start = newStart
        data.workouts[at].end = newEnd
        let id = data.workouts[at].id
        data.workouts.sort { $0.start > $1.start }
        let device = Self.device
        write { db in
            guard var row = try await db.liftSessions(deviceId: device, fromTs: start, toTs: start).first(where: { $0.id == id }) else { return }
            let sets = try await db.liftSets(sessionId: id)
            row.startTs = newStart
            row.endTs = newEnd
            // The table finds a workout by its start, so moving one is taking it out and putting it back.
            _ = try await db.deleteLiftSession(id: id)
            _ = try await db.upsertLiftSessions([row])
            _ = try await db.upsertLiftSets(sets)
        }
    }

    func deleteWorkout(_ id: String) {
        data.workouts.removeAll { $0.id == id }
        write { _ = try await $0.deleteLiftSession(id: id) }
    }

    func markDay(_ day: TrainDay, _ mark: DayMark?) { changeSettings { $0.dates[day] = mark } }

    /// Marks the same weekday of every week, and drops a one-off mark on the day that would hide it.
    func markWeekday(_ day: TrainDay, _ mark: DayMark?) {
        changeSettings {
            $0.week[day.weekday] = mark
            $0.dates[day] = nil
        }
    }
}
